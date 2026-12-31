"""Hermes Studio API v1 — engine-independent contract for the Android app."""
from __future__ import annotations
import asyncio
import hashlib
import json
import logging
import mimetypes
import random

import httpx
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import Depends, FastAPI, File, HTTPException, Query, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, StreamingResponse

from . import db
from .auth import get_or_create_token, require_auth
from .comfy import ComfyUIAdapter
from .config import (
    API_VERSION, ASSETS_DIR, BACKEND_VERSION, COMFY_URL, DATA_DIR, LIBRARY_ROOT,
    MANAGER_KEY, MANAGER_URL, MAX_UPLOAD_MB, STAGING_DIR, THUMBS_DIR, UPLOADS_DIR,
)
from .manager import ManagerClient
from .models import (
    AssetOut, CapabilitiesOut, CapabilityTask, GpuOut, HealthOut, JobCreate, JobOut,
    LibraryEntry, LibraryImport, LibraryOut, ProjectIn, ProjectOut, PruneIn, PruneOut,
)
from .storage import make_thumb, probe_video, safe_name, video_thumb
from .workflows import DEFAULT_NEGATIVE, apply_style, video_negative_prompt

# Single worker: serialized dispatch matches VRAM reality (never assume 2 heavy models resident).
_worker_task: asyncio.Task | None = None
_stop = asyncio.Event()
_log = logging.getLogger("hermes-studio")


def _comfy() -> ComfyUIAdapter:
    return ComfyUIAdapter(COMFY_URL)


def _manager() -> ManagerClient:
    return ManagerClient(MANAGER_URL, MANAGER_KEY)


def _job_row_to_out(r) -> JobOut:
    params = json.loads(r["params"] or "{}")
    return JobOut(
        id=r["id"], taskType=r["task_type"], status=r["status"],
        engine=r["engine"], model=r["model"], prompt=r["prompt"],
        width=params.get("width"), height=params.get("height"),
        steps=params.get("steps"), seed=params.get("seed"),
        duration=params.get("duration"), asset_ids=params.get("asset_ids") or [],
        video_mode=params.get("video_mode"),
        comfy_prompt_id=r["comfy_prompt_id"], progress=r["progress"],
        phase=r["phase"] if "phase" in r.keys() else None,
        error=r["error"], outputs=json.loads(r["outputs"] or "[]"),
        created_at=db.iso(r["created_at"]), updated_at=db.iso(r["updated_at"]),
    )


async def _recover_once() -> dict:
    """Rimette in carreggiata i job interrotti (restart/crash).

    preparing -> failed: il submit al manager può essere già passato ma senza
    mid salvato non possiamo riconciliare; meglio perdere un render che
    duplicarlo (violerebbe la serialità GPU).
    running -> queued (reconcile via existing_mid, mai doppi submit).
    cancelling -> cancelled (+ cancel propagato al manager per non lasciare
    orfani su GPU). Ritorna conteggi e mid da cancellare per log/test.
    """
    cx = db.connect()
    try:
        n0 = cx.execute(
            "UPDATE jobs SET status='failed', error=?, phase=NULL, progress=NULL, updated_at=? "
            "WHERE status='preparing' AND (comfy_prompt_id IS NULL OR comfy_prompt_id='')",
            ("interrotto durante il submit: rilancia il job", db.now()),
        ).rowcount
        n1 = cx.execute(
            "UPDATE jobs SET status='queued', phase=NULL, progress=NULL, updated_at=? "
            "WHERE status='running' OR (status='preparing' AND comfy_prompt_id IS NOT NULL AND comfy_prompt_id<>'')",
            (db.now(),),
        ).rowcount
        mids = [r[0] for r in cx.execute(
            "SELECT comfy_prompt_id FROM jobs WHERE status='cancelling'").fetchall()
            if r[0]]
        n2 = cx.execute(
            "UPDATE jobs SET status='cancelled', updated_at=? WHERE status='cancelling'",
            (db.now(),),
        ).rowcount
        cx.commit()
        return {"requeued": n1, "cancelled": n2, "failed_submit": n0, "cancel_mids": mids}
    finally:
        cx.close()


async def _dispatch_loop() -> None:
    """Background worker: queued -> preparing -> running -> completed/failed.

    Survives app close (jobs in SQLite). Al restart, TUTTI i job attivi
    (preparing/running/cancelling) tornano in coda o terminali: il worker
    non sottomette mai due volte (se esiste già un manager id lo riusa e
    riconcilia via GET /jobs/{mid}), quindi il requeue è sempre sicuro.
    """
    from .config import DB_PATH  # noqa
    await asyncio.sleep(1.0)
    counts = await _recover_once()
    if counts["requeued"] or counts["cancelled"] or counts.get("failed_submit"):
        _log.info("recovery: %d requeued, %d cancelled, %d submit interrotti",
                  counts["requeued"], counts["cancelled"], counts.get("failed_submit", 0))
    for mid in counts.get("cancel_mids", []):
        try:
            await _manager().cancel_job(mid)
        except Exception as e:
            _log.warning("recovery: cancel manager %s fallita: %s", mid, e)
    while not _stop.is_set():
        cx = db.connect()
        try:
            row = cx.execute(
                "SELECT * FROM jobs WHERE status='queued' ORDER BY created_at LIMIT 1"
            ).fetchone()
            jid = row["id"] if row else None
        finally:
            cx.close()
        if jid is None:
            await asyncio.sleep(2.0)
            continue
        try:
            await _run_one(jid)
        except asyncio.CancelledError:
            raise
        except Exception:
            # Un singolo job guasto non deve mai uccidere il worker:
            # logga e marca failed, gli altri job continuano.
            _log.exception("worker: job %s crashato fuori dal flusso gestito", jid)
            try:
                c2 = db.connect()
                try:
                    c2.execute(
                        "UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=? "
                        "AND status IN ('queued','preparing','running')",
                        ("worker crash: vedi log servizio", db.now(), jid))
                    c2.commit()
                finally:
                    c2.close()
            except Exception:
                pass
        await asyncio.sleep(0.5)


async def _run_one(job_id: str) -> None:
    cx = db.connect()
    try:
        row = cx.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
        if row is None:
            return
        task_type = row["task_type"]
    finally:
        cx.close()
    if task_type == "video":
        await _run_one_video(job_id)
    else:
        await _run_one_image(job_id)


async def _stage_manager_input(job_id: str, asset_id: str, tag: str = "") -> str | None:
    """Copia un asset libreria nella staging fidata dal manager.

    Ritorna il path assoluto o None (asset mancante/file illeggibile/staging
    impossibile). Il chiamante cancella il file dopo il submit accettato.
    Il manager mappa INPUT_IMAGE_{n} in ordine di lista (max 4, i template
    reali ne usano 1-2: Qwen edit 2, H3 16:9 uno, H3 9:16 due).
    """
    import shutil as _sh
    cx = db.connect()
    try:
        rr = cx.execute("SELECT rel_path FROM assets WHERE id=?", (asset_id,)).fetchone()
    finally:
        cx.close()
    if not rr:
        return None
    cand = ASSETS_DIR / safe_name(rr["rel_path"])
    # Niente symlink in staging: come download/thumb, solo file reali.
    if not cand.is_file() or cand.is_symlink():
        return None
    stage_dir = STAGING_DIR
    try:
        stage_dir.mkdir(parents=True, exist_ok=True)
    except OSError:
        pass
    stage = stage_dir / f"hs_{job_id}_in{tag}{cand.suffix.lower() or '.png'}"
    try:
        await asyncio.to_thread(_sh.copyfile, str(cand.resolve()), stage)
    except OSError:
        return None
    return str(stage)


async def _stage_manager_video(job_id: str, asset_id: str) -> str | None:
    """Copia un video della libreria nella staging fidata del manager.

    Gli asset Studio vivono in /var/lib/hermes-studio (fuori dalle root fidate
    del manager): senza staging il submit viene rifiutato. Ritorna il path o
    None; il chiamante cancella dopo il submit.
    """
    import shutil as _sh
    cx = db.connect()
    try:
        rr = cx.execute("SELECT rel_path, kind FROM assets WHERE id=?", (asset_id,)).fetchone()
    finally:
        cx.close()
    if not rr or rr["kind"] != "video":
        return None
    cand = ASSETS_DIR / safe_name(rr["rel_path"])
    if not cand.is_file() or cand.is_symlink() or cand.suffix.lower() not in (".mp4", ".webm", ".mkv", ".mov", ".m4v"):
        return None
    stage_dir = STAGING_DIR
    try:
        stage_dir.mkdir(parents=True, exist_ok=True)
    except OSError:
        pass
    stage = stage_dir / f"hs_{job_id}_refvideo{cand.suffix.lower()}"
    try:
        await asyncio.to_thread(_sh.copyfile, str(cand.resolve()), stage)
    except OSError:
        return None
    return str(stage)


def _unstage(path: str | None) -> None:
    if not path:
        return
    try:
        from pathlib import Path as _P
        p = _P(path)
        if p.is_file():
            p.unlink()
    except OSError:
        pass


async def _run_one_image(job_id: str) -> None:
    """Text-to-image (preset create_image) o image-to-image (preset edit_image,
    con start frame) via GPU-manager. Niente Comfy diretto: in AUTO il manager
    fa unload LLM -> avvio Comfy -> run -> restore LLM."""
    cx = db.connect()
    try:
        row = cx.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
        if row is None or row["status"] not in ("queued", "running"):
            return
        # Reconcile: se ha già un manager id (restart), non risottomettere.
        existing_mid = row["comfy_prompt_id"]
        prompt_text = row["prompt"]
        params = json.loads(row["params"] or "{}")
        if row["status"] == "queued":
            # Atomico: se nel frattempo è arrivato un cancel, rowcount==0 e si esce.
            cur = cx.execute(
                "UPDATE jobs SET status='preparing', updated_at=? WHERE id=? AND status='queued'",
                (db.now(), job_id),
            )
            cx.commit()
            if cur.rowcount == 0:
                return
    finally:
        cx.close()

    cx = db.connect()
    try:
        mgr = _manager()
        mid = existing_mid
        if mid:
            cx.execute(
                "UPDATE jobs SET status='running', phase='submitted', updated_at=? "
                "WHERE id=? AND status='preparing'",
                (db.now(), job_id),
            )
            cx.commit()
        if not mid:
            preset = params.get("image_preset") or "create_image"
            submit_params = {
                "prompt": prompt_text,
                "negative_prompt": params.get("negative_prompt") or DEFAULT_NEGATIVE,
                "width": int(params.get("width") or 1024),
                "height": int(params.get("height") or 1024),
                "seed": int(params.get("seed") if params.get("seed") is not None else random.randint(0, 2**31 - 1)),
                "steps": int(params.get("steps") or 20),
            }
            staged: list[str] = []
            if preset == "edit_image":
                aids = (params.get("asset_ids") or [])[:10]
                if not aids:
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                               "WHERE id=? AND status IN ('queued','preparing')",
                               ("edit richiede asset_ids con almeno 1 immagine di partenza", db.now(), job_id))
                    cx.commit()
                    return
                for i, aid_in in enumerate(aids):
                    p = await _stage_manager_input(job_id, aid_in, str(i + 1))
                    if p:
                        staged.append(p)
                # Mai render con meno riferimenti del richiesto: cambierebbe
                # significato (o fallirebbe con errore opaco del manager).
                if len(staged) != len(aids):
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                               "WHERE id=? AND status IN ('queued','preparing')",
                               (f"immagini di partenza mancanti: {len(aids) - len(staged)}/{len(aids)}", db.now(), job_id))
                    cx.commit()
                    for _s in staged:
                        _unstage(_s)
                    return
                submit_params = {**submit_params, "input_images": staged}
            try:
                res = await mgr.submit_image(preset, submit_params)
                mid = str(res.get("job_id") or res.get("id") or "")
                if not mid:
                    raise ValueError(f"manager senza job_id: {res}")
            except Exception as e:  # Manager giù o coda piena -> failed onesto
                cx.execute(
                    "UPDATE jobs SET status='failed', error=?, updated_at=? "
                    "WHERE id=? AND status IN ('queued','preparing')",
                    (f"manager submit failed: {e}", db.now(), job_id),
                )
                cx.commit()
                return
            finally:
                for _s in staged:
                    _unstage(_s)
            # Persisti subito il mid: un crash prima del flip non deve
            # perdere l'id (recovery può riagganciarlo, non risottomettere).
            cx.execute("UPDATE jobs SET comfy_prompt_id=?, updated_at=? WHERE id=?",
                       (mid, db.now(), job_id))
            cx.commit()
            # Flip condizionale: se nel frattempo è arrivato un cancel, non
            # sovrascrivere 'cancelling' — cancella il job manager e chiudi.
            cur = cx.execute(
                "UPDATE jobs SET status='running', phase='submitted', updated_at=? "
                "WHERE id=? AND status='preparing'",
                (db.now(), job_id),
            )
            cx.commit()
            if cur.rowcount == 0:
                try:
                    await mgr.cancel_job(mid)
                except Exception:
                    pass
                cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?",
                           (db.now(), job_id))
                cx.commit()
                return
        # Poll manager (primo run include unload LLM + boot Comfy: 5s x 360 = 30min max).
        errs = 0
        for _ in range(360):
            await asyncio.sleep(5.0)
            # cancel check (connessione breve, sempre chiusa)
            cc = db.connect()
            try:
                cur = cc.execute("SELECT status FROM jobs WHERE id=?", (job_id,)).fetchone()
                cur_status = cur["status"] if cur else None
            finally:
                cc.close()
            if cur_status in ("cancelling", "cancelled"):
                try:
                    await mgr.cancel_job(mid)
                except Exception:
                    pass
                cc2 = db.connect()
                try:
                    cc2.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), job_id))
                    cc2.commit()
                finally:
                    cc2.close()
                return
            if cur_status not in ("running", "preparing"):
                return
            try:
                st = await mgr.get_job(mid)
            except httpx.HTTPStatusError as e:
                if e.response.status_code == 404:
                    # Manager riavviato/DB reset: il job non esiste più.
                    # Fallire subito invece di bloccare la coda per 30/90 min.
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=?",
                               ("job perso dal manager (404): rilancia", db.now(), job_id))
                    cx.commit()
                    return
                continue
            except Exception as e:
                errs += 1
                if errs >= 6:
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                               "WHERE id=? AND status IN ('running','preparing')",
                               (f"manager irraggiungibile: {e}"[:500], db.now(), job_id))
                    cx.commit()
                    return
                continue
            errs = 0
            mstatus = str(st.get("status") or "")
            mphase = str(st.get("phase") or "")
            try:
                prog = float(st.get("progress") or 0)
            except (TypeError, ValueError):
                prog = 0.0
            if prog > 0:
                # Fase solo se il manager la riporta: mai cancellare quella nota.
                if mphase:
                    cx.execute("UPDATE jobs SET progress=?, phase=?, updated_at=? WHERE id=?",
                               (max(0.05, min(0.99, prog)), mphase, db.now(), job_id))
                else:
                    cx.execute("UPDATE jobs SET progress=?, updated_at=? WHERE id=?",
                               (max(0.05, min(0.99, prog)), db.now(), job_id))
                cx.commit()
            elif mphase:
                cx.execute("UPDATE jobs SET phase=?, updated_at=? WHERE id=?",
                           (mphase, db.now(), job_id))
                cx.commit()
            if mstatus == "done":
                await _finish_image_job(cx, job_id, st)
                return
            if mstatus in ("failed", "cancelled"):
                cx.execute("UPDATE jobs SET status=?, error=?, updated_at=? WHERE id=?",
                           ("cancelled" if mstatus == "cancelled" else "failed",
                            str(st.get("error") or "")[:500], db.now(), job_id))
                cx.commit()
                return
            cx.execute("UPDATE jobs SET updated_at=? WHERE id=?",
                       (db.now(), job_id))
            cx.commit()
        # Timeout: cancella il job sul manager, altrimenti continuerebbe a
        # occupare la GPU mentre la coda passa al successivo.
        try:
            await mgr.cancel_job(mid)
        except Exception as e:
            _log.warning("timeout image: cancel manager %s fallita: %s", mid, e)
        cur = cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=? AND status IN ('running','preparing')",
                   ("timeout attesa manager image", db.now(), job_id))
        cx.commit()
        if cur.rowcount == 0:
            cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), job_id))
            cx.commit()
    finally:
        try:
            cx.close()
        except Exception:
            pass


async def _finish_image_job(cx, job_id: str, st: dict) -> None:
    from pathlib import Path as _P
    paths = st.get("result_paths") or []
    if isinstance(paths, str):
        paths = [paths]

    def rank(p: str) -> int:
        n = p.lower()
        if n.endswith((".png", ".jpg", ".jpeg", ".webp")):
            return 0
        return 1

    src = None
    for p in sorted([x for x in paths if isinstance(x, str)], key=rank):
        pp = _P(p)
        try:
            # Solo immagini vere: niente file arbitrari in libreria.
            if pp.suffix.lower() not in (".png", ".jpg", ".jpeg", ".webp"):
                continue
            if pp.is_file() and not pp.is_symlink():
                src = pp
                break
        except OSError:
            continue
    if src is None:
        cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=?",
                   ("manager done ma nessun file immagine", db.now(), job_id))
        cx.commit()
        return
    import shutil as _sh
    rel = safe_name(f"{job_id}_{src.stem}") + src.suffix.lower()
    dest = (ASSETS_DIR / safe_name(rel)).resolve()
    assert dest.is_relative_to(ASSETS_DIR.resolve()), "path traversal blocked"
    dest.parent.mkdir(parents=True, exist_ok=True)
    await asyncio.to_thread(_sh.copyfile, src, dest)
    ex = cx.execute("SELECT id FROM assets WHERE rel_path=?", (rel,)).fetchone()
    if ex:
        aid = ex["id"]
    else:
        aid = db.new_id("ast")
        cx.execute(
            "INSERT INTO assets(id,kind,rel_path,job_id,created_at) VALUES(?,?,?,?,?)",
            (aid, "image", rel, job_id, db.now()),
        )
        cx.commit()
    try:
        from PIL import Image as _I
        with _I.open(dest) as _im:
            w, h = _im.size
        cx.execute("UPDATE assets SET width=?, height=? WHERE id=?", (w, h, aid))
        cx.commit()
    except Exception:
        pass
    await asyncio.to_thread(make_thumb, dest, aid)
    # Terminale condizionale: un cancel arrivato mentre si copiava vince sul done.
    cur = cx.execute(
        "UPDATE jobs SET status='completed', progress=1.0, outputs=?, updated_at=? "
        "WHERE id=? AND status IN ('running','preparing')",
        (json.dumps([aid]), db.now(), job_id),
    )
    cx.commit()
    if cur.rowcount == 0:
        # Cancel durante la copia: niente asset orfano in libreria.
        cx.execute("DELETE FROM assets WHERE id=?", (aid,))
        cx.commit()
        for p in (dest, THUMBS_DIR / (safe_name(aid) + ".jpg")):
            try:
                p.unlink()
            except OSError:
                pass
        cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?",
                   (db.now(), job_id))
        cx.commit()


async def _run_one_video(job_id: str) -> None:
    """Image-to-video via GPU-manager (preset turbo H3). Niente Comfy diretto:
    la coda/VRAM resta arbitrata dal manager."""
    cx = db.connect()
    try:
        row = cx.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
        if row is None or row["status"] not in ("queued", "running"):
            return
        prompt_text = row["prompt"]
        existing_mid = row["comfy_prompt_id"]
        params = json.loads(row["params"] or "{}")
        if row["status"] == "queued":
            # Atomico: se nel frattempo è arrivato un cancel, rowcount==0 e si esce.
            cur = cx.execute(
                "UPDATE jobs SET status='preparing', updated_at=? WHERE id=? AND status='queued'",
                (db.now(), job_id),
            )
            cx.commit()
            if cur.rowcount == 0:
                return
    finally:
        cx.close()

    cx = db.connect()
    try:
        mgr = _manager()
        mid = existing_mid
        if mid:
            cx.execute(
                "UPDATE jobs SET status='running', phase='submitted', updated_at=? "
                "WHERE id=? AND status='preparing'",
                (db.now(), job_id),
            )
            cx.commit()
        if not mid:
            mode = params.get("video_mode") or "i2v"
            aids = (params.get("asset_ids") or [])[:4]
            staged: list[str] = []
            for i, aid_in in enumerate(aids):
                p = await _stage_manager_input(job_id, aid_in, str(i + 1))
                if p:
                    staged.append(p)
            if mode not in ("t2v", "v2v") and len(staged) != len(aids):
                cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                           "WHERE id=? AND status IN ('queued','preparing')",
                           (f"immagini di partenza mancanti: {len(aids) - len(staged)}/{len(aids)}", db.now(), job_id))
                cx.commit()
                for _s in staged:
                    _unstage(_s)
                return
            preset = params.get("video_preset") or "journey_video_preview"
            mparams = {
                "prompt": prompt_text,
                "negative_prompt": params.get("negative_prompt") or DEFAULT_NEGATIVE,
                "input_images": staged,
                "width": int(params.get("width") or 1344),
                "height": int(params.get("height") or 768),
                "seed": int(params.get("seed") if params.get("seed") is not None else random.randint(0, 2**31 - 1)),
            }
            staged_video: str | None = None
            if mode == "v2v":
                vid = params.get("input_video_asset_id")
                staged_video = await _stage_manager_video(job_id, vid or "")
                if not staged_video:
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                               "WHERE id=? AND status IN ('queued','preparing')",
                               ("video di partenza non trovato in libreria", db.now(), job_id))
                    cx.commit()
                    return
                mparams["input_video"] = staged_video
            # Durata solo se richiesta (default manager: ~5s @24fps); il manager
            # calcola i frame dalla durata, clamp 22..3600.
            try:
                _dur = float(params.get("duration") or 0)
            except (TypeError, ValueError):
                _dur = 0
            if _dur > 0:
                mparams["duration"] = _dur
            try:
                res = await mgr.submit_video(preset, mparams)
                mid = str(res.get("job_id") or res.get("id") or "")
                if not mid:
                    raise ValueError(f"manager senza job_id: {res}")
            except Exception as e:
                cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                           "WHERE id=? AND status IN ('queued','preparing')",
                           (f"manager submit failed: {e}", db.now(), job_id))
                cx.commit()
                return
            finally:
                for _s in staged:
                    _unstage(_s)
                _unstage(staged_video)
            cx.execute("UPDATE jobs SET comfy_prompt_id=?, updated_at=? WHERE id=?",
                       (mid, db.now(), job_id))
            cx.commit()
            # Flip condizionale: se nel frattempo è arrivato un cancel, non
            # sovrascrivere 'cancelling' — cancella il job manager e chiudi.
            cur = cx.execute(
                "UPDATE jobs SET status='running', phase='submitted', updated_at=? "
                "WHERE id=? AND status='preparing'",
                (db.now(), job_id),
            )
            cx.commit()
            if cur.rowcount == 0:
                try:
                    await mgr.cancel_job(mid)
                except Exception:
                    pass
                cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?",
                           (db.now(), job_id))
                cx.commit()
                return
        # Poll manager (render lunghi: 10s x 540 = 90min max, seriale come le immagini).
        errs = 0
        for _ in range(540):
            await asyncio.sleep(10.0)
            cc = db.connect()
            try:
                cur = cc.execute("SELECT status FROM jobs WHERE id=?", (job_id,)).fetchone()
                cur_status = cur["status"] if cur else None
            finally:
                cc.close()
            if cur_status in ("cancelling", "cancelled"):
                try:
                    await mgr.cancel_job(mid)
                except Exception:
                    pass
                cc2 = db.connect()
                try:
                    cc2.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), job_id))
                    cc2.commit()
                finally:
                    cc2.close()
                return
            if cur_status not in ("running", "preparing"):
                return
            try:
                st = await mgr.get_job(mid)
            except httpx.HTTPStatusError as e:
                if e.response.status_code == 404:
                    # Manager riavviato/DB reset: il job non esiste più.
                    # Fallire subito invece di bloccare la coda per 30/90 min.
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=?",
                               ("job perso dal manager (404): rilancia", db.now(), job_id))
                    cx.commit()
                    return
                continue
            except Exception as e:
                errs += 1
                if errs >= 6:
                    cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? "
                               "WHERE id=? AND status IN ('running','preparing')",
                               (f"manager irraggiungibile: {e}"[:500], db.now(), job_id))
                    cx.commit()
                    return
                continue
            errs = 0
            mstatus = str(st.get("status") or "")
            mphase = str(st.get("phase") or "")
            try:
                prog = float(st.get("progress") or 0)
            except (TypeError, ValueError):
                prog = 0.0
            if prog > 0:
                # Fase solo se il manager la riporta: mai cancellare quella nota.
                if mphase:
                    cx.execute("UPDATE jobs SET progress=?, phase=?, updated_at=? WHERE id=?",
                               (max(0.05, min(0.99, prog)), mphase, db.now(), job_id))
                else:
                    cx.execute("UPDATE jobs SET progress=?, updated_at=? WHERE id=?",
                               (max(0.05, min(0.99, prog)), db.now(), job_id))
                cx.commit()
            elif mphase:
                cx.execute("UPDATE jobs SET phase=?, updated_at=? WHERE id=?",
                           (mphase, db.now(), job_id))
                cx.commit()
            if mstatus == "done":
                await _finish_video_job(cx, job_id, st)
                return
            if mstatus in ("failed", "cancelled"):
                cx.execute("UPDATE jobs SET status=?, error=?, updated_at=? WHERE id=?",
                           ("cancelled" if mstatus == "cancelled" else "failed",
                            str(st.get("error") or "")[:500], db.now(), job_id))
                cx.commit()
                return
            cx.execute("UPDATE jobs SET updated_at=? WHERE id=?",
                       (db.now(), job_id))
            cx.commit()
        try:
            await mgr.cancel_job(mid)
        except Exception as e:
            _log.warning("timeout video: cancel manager %s fallita: %s", mid, e)
        cur = cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=? AND status IN ('running','preparing')",
                   ("timeout attesa manager video", db.now(), job_id))
        cx.commit()
        if cur.rowcount == 0:
            cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), job_id))
            cx.commit()
    finally:
        try:
            cx.close()
        except Exception:
            pass


async def _finish_video_job(cx, job_id: str, st: dict) -> None:
    from pathlib import Path as _P
    paths = st.get("result_paths") or []
    if isinstance(paths, str):
        paths = [paths]

    def rank(p: str) -> int:
        n = p.lower()
        if n.endswith(".h264.mp4"):
            return 0
        if n.endswith(".mp4"):
            return 1
        if n.endswith((".webm", ".mov", ".mkv", ".m4v")):
            return 2
        return 3

    src = None
    for p in sorted([x for x in paths if isinstance(x, str)], key=rank):
        pp = _P(p)
        try:
            # Allowlist estensioni + niente symlink: anche se il manager è
            # locale e fidato, non si copia mai roba arbitraria in libreria.
            if pp.suffix.lower() not in (".mp4", ".webm", ".mov", ".mkv", ".m4v",
                                         ".png", ".jpg", ".jpeg", ".webp"):
                continue
            if pp.is_file() and not pp.is_symlink():
                src = pp
                break
        except OSError:
            continue
    if src is None:
        cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=?",
                   ("manager done ma nessun file video", db.now(), job_id))
        cx.commit()
        return
    # Se nel frattempo è arrivato un cancel, non convertire per niente.
    cc = db.connect()
    try:
        _cur = cc.execute("SELECT status FROM jobs WHERE id=?", (job_id,)).fetchone()
    finally:
        cc.close()
    if _cur and _cur["status"] in ("cancelling", "cancelled"):
        cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), job_id))
        cx.commit()
        return
    # Copia in asset store (mp4 diretto; APNG/altro convertito per Android).
    import shutil as _sh
    if src.suffix.lower() in (".mp4", ".webm", ".mov", ".mkv", ".m4v"):
        rel = safe_name(f"{job_id}_{src.stem}") + src.suffix.lower()
        dest = (ASSETS_DIR / safe_name(rel)).resolve()
        assert dest.is_relative_to(ASSETS_DIR.resolve()), "path traversal blocked"
        dest.parent.mkdir(parents=True, exist_ok=True)
        await asyncio.to_thread(_sh.copyfile, src, dest)
    else:
        rel = f"{job_id}_video.mp4"
        dest = (ASSETS_DIR / safe_name(rel)).resolve()
        assert dest.is_relative_to(ASSETS_DIR.resolve()), "path traversal blocked"
        dest.parent.mkdir(parents=True, exist_ok=True)
        import subprocess as _sp
        try:
            r = await asyncio.to_thread(
                _sp.run,
                ["ffmpeg", "-y", "-v", "error", "-i", str(src),
                 "-c:v", "libx264", "-preset", "medium", "-crf", "20",
                 "-pix_fmt", "yuv420p", "-movflags", "+faststart", "-r", "24", str(dest)],
                capture_output=True, timeout=900)
            if r.returncode != 0 or not dest.is_file():
                raise RuntimeError("conversione mp4 fallita")
        except Exception as e:
            cx.execute("UPDATE jobs SET status='failed', error=?, updated_at=? WHERE id=?",
                       (f"ffmpeg convert failed: {e}", db.now(), job_id))
            cx.commit()
            return
    meta = await asyncio.to_thread(probe_video, dest)
    ex = cx.execute("SELECT id FROM assets WHERE rel_path=?", (rel,)).fetchone()
    if ex:
        aid = ex["id"]
    else:
        aid = db.new_id("ast")
        cx.execute(
            "INSERT INTO assets(id,kind,rel_path,job_id,width,height,duration,created_at) VALUES(?,?,?,?,?,?,?,?)",
            (aid, "video", rel, job_id, meta.get("width"), meta.get("height"),
             meta.get("duration"), db.now()),
        )
        cx.commit()
    th = await asyncio.to_thread(video_thumb, dest, aid)
    _ = th
    # Terminale condizionale: un cancel arrivato durante copia/ffmpeg vince sul done.
    cur = cx.execute(
        "UPDATE jobs SET status='completed', progress=1.0, outputs=?, updated_at=? "
        "WHERE id=? AND status IN ('running','preparing')",
        (json.dumps([aid]), db.now(), job_id),
    )
    cx.commit()
    if cur.rowcount == 0:
        cx.execute("DELETE FROM assets WHERE id=?", (aid,))
        cx.commit()
        for p in (dest, THUMBS_DIR / (safe_name(aid) + ".jpg")):
            try:
                p.unlink()
            except OSError:
                pass
        cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?",
                   (db.now(), job_id))
        cx.commit()


@asynccontextmanager
async def lifespan(app: FastAPI):
    global _worker_task
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    THUMBS_DIR.mkdir(parents=True, exist_ok=True)
    UPLOADS_DIR.mkdir(parents=True, exist_ok=True)
    get_or_create_token()
    _stop.clear()
    _worker_task = asyncio.create_task(_dispatch_loop())
    yield
    _stop.set()
    if _worker_task:
        _worker_task.cancel()
        try:
            await _worker_task
        except asyncio.CancelledError:
            pass
        except Exception:
            _log.exception("worker: errore in shutdown")

app = FastAPI(
    title="Hermes Studio", version=BACKEND_VERSION, lifespan=lifespan,
    # Nessuna superficie non autenticata: docs/openapi disabilitati.
    docs_url=None, redoc_url=None, openapi_url=None,
)
# Private LAN client (native app). No wildcard CORS for browsers; app is native.
# OPTIONS incluso per preflight di eventuali WebView/debug locali.
app.add_middleware(
    CORSMiddleware, allow_origins=[], allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization"],
)


@app.get("/api/v1/health", response_model=HealthOut)
async def health():
    return HealthOut(backend_version=BACKEND_VERSION, api_version=API_VERSION)


@app.get("/api/v1/capabilities", response_model=CapabilitiesOut)
async def capabilities(_: None = Depends(require_auth)):
    return CapabilitiesOut(
        image=[
            CapabilityTask(task="text-to-image", engine="comfyui", model="qwen-image-2.1-UC-Q4_K_M",
                           enabled=True, max_width=2048, max_height=2048,
                           notes="Workflow qwen-t2i v1 (euler/simple, cfg 1.0). Batch via coda."),
            CapabilityTask(task="image-to-image", engine="comfyui", model="qwen-image-2.1-edit",
                           enabled=True, max_width=2560, max_height=2560,
                           notes="Preset manager edit_image (Qwen edit, input staged). Fino a 10 immagini di riferimento: più riferimenti = più VRAM e tempo.",
                           supports_reference=True, max_refs=10),
            CapabilityTask(task="text-to-image", engine="comfyui", model="dreamlite2",
                           enabled=True, max_width=2048, max_height=2048,
                           notes="DreamLite2 Base: generazione locale con preset dreamlite2_t2i."),
            CapabilityTask(task="image-to-image", engine="comfyui", model="dreamlite2",
                           enabled=True, max_width=2048, max_height=2048,
                           notes="DreamLite2 Edit: un riferimento immagine con preset dreamlite2_edit.",
                           supports_reference=True, max_refs=1),
        ],
        video=[
            CapabilityTask(task="text-to-video", engine="comfyui", model="minimax-h3-turbo-4step",
                           enabled=True,
                           notes="Preset manager journey_video_t2v (turbo 4-step, template derivato da i2v validato)."),
            CapabilityTask(task="image-to-video", engine="comfyui", model="minimax-h3-turbo-4step",
                           enabled=True, max_width=1344, max_height=1344,
                           notes="Modalità: i2v (1 frame), first_last (2 frame), ref2va (1-4 reference), t2v (solo testo), v2v (video→reframe 9:16).",
                           supports_reference=True, max_refs=4),
        ],
    )


@app.get("/api/v1/status")
async def status(_: None = Depends(require_auth)):
    out: dict = {"backend": BACKEND_VERSION, "comfy": {}, "manager": {}}
    try:
        out["comfy"]["queue"] = await _comfy().queue()
    except Exception as e:
        out["comfy"]["error"] = str(e)[:300]
    try:
        out["manager"] = await _manager().status()
    except Exception as e:
        out["manager"] = {"error": str(e)[:300]}
    # Campi piatti per client tipizzati (Moshi): stato orchestrazione GPU.
    try:
        out["manager_state"] = str(out["manager"].get("current_state") or "")
        out["manager_desired"] = str(out["manager"].get("desired_mode") or "")
    except Exception:
        out["manager_state"] = ""
        out["manager_desired"] = ""
    cx = db.connect()
    try:
        q = cx.execute("SELECT COUNT(*) c FROM jobs WHERE status IN ('queued','preparing','running','cancelling')").fetchone()
        out["queue_length"] = q["c"]
        import shutil
        du = shutil.disk_usage(str(DATA_DIR))
        out["storage"] = {"free_gb": round(du.free / 1e9, 1), "total_gb": round(du.total / 1e9, 1)}
    finally:
        cx.close()
    return out


@app.get("/api/v1/gpu", response_model=list[GpuOut])
async def gpu(_: None = Depends(require_auth)):
    """Telemetria GPU live via nvidia-smi (server hermes). 503 se assente."""
    import shutil as _sh
    import subprocess as _sp
    if not _sh.which("nvidia-smi"):
        raise HTTPException(503, "nvidia-smi non disponibile")
    try:
        r = await asyncio.to_thread(
            _sp.run,
            ["nvidia-smi", "--query-gpu=index,name,temperature.gpu,utilization.gpu,memory.used,memory.total",
             "--format=csv,noheader,nounits"],
            capture_output=True, text=True, timeout=10)
    except Exception as e:
        raise HTTPException(503, f"nvidia-smi fallito: {e}")
    if r.returncode != 0:
        raise HTTPException(503, f"nvidia-smi errore: {(r.stderr or '')[:200]}")
    out: list[GpuOut] = []
    import csv as _csv
    for parts in _csv.reader((r.stdout or "").splitlines()):
        parts = [p.strip() for p in parts]
        if len(parts) < 5:
            continue
        try:
            idx = int(float(parts[0]))
        except (TypeError, ValueError):
            continue

        def num(x: str) -> float | None:
            try:
                return float(x.split()[0].replace("%", ""))
            except (TypeError, ValueError, IndexError):
                return None

        out.append(GpuOut(index=idx, name=parts[1], temp_c=num(parts[2]),
                          util_pct=num(parts[3]), mem_used_mb=num(parts[4]),
                          mem_total_mb=num(parts[5]) if len(parts) > 5 else None))
    return out


# Cap area: il manager rifiuta oltre con 400 onesto (validate_workflow).
# Video: tetto stretto anti-OOM (i preset turbo stanno a 1344x768 max).
# Immagini: tetto 2K per still con SaveImage (proprietario 2026-11-12),
# video e workflow senza output restano al tetto stretto.
_VIDEO_AREA_CAP_PX = 1032192
_IMAGE_AREA_CAP_PX = 2560 * 1440


def _norm_wh(w: int | None, h: int | None, max_area: int = _IMAGE_AREA_CAP_PX) -> tuple[int, int]:
    w = w or 1024
    h = h or 1024
    # snap to 32px (regola latente H3, default conservativo anche per Qwen:
    # le dimensioni reali finiscono nel job e nell'asset, niente sorprese)
    w, h = max(64, w // 32 * 32), max(64, h // 32 * 32)
    if w * h > max_area:
        import math as _math
        s = _math.sqrt(max_area / (w * h))
        w, h = max(64, int(w * s) // 32 * 32), max(64, int(h * s) // 32 * 32)
    return w, h


VIDEO_MODE_PRESETS = {
    "i2v": "journey_video_preview",           # 1 start frame
    "first_last": "journey_video_preview_chained",  # primo + ultimo frame
    "ref2va": "journey_video_preview_ref2va",  # 1..4 reference images
    "t2v": "journey_video_t2v",               # solo testo
    "v2v": "journey_video_reframe916",        # video input -> reframe 9:16
}


def _video_mode(body: "JobCreate") -> str:
    mode = (body.video_mode or "i2v").strip().lower()
    if mode not in VIDEO_MODE_PRESETS:
        raise HTTPException(422, f"video_mode non valido: {mode}")
    return mode


@app.post("/api/v1/jobs", response_model=JobOut, status_code=201)
async def create_job(body: JobCreate, _: None = Depends(require_auth)):
    prompt = body.prompt.strip()
    if not prompt:
        raise HTTPException(422, "prompt vuoto")
    is_video = body.taskType.value == "video"
    engine = body.engine or "comfyui"
    cx = db.connect()
    try:
        # Fail-fast: gli asset di partenza devono esistere (e per i video
        # devono essere immagini), altrimenti 404/422 subito invece di un
        # ciclo seriale sprecato nel worker.
        if body.asset_ids:
            if not is_video and len(body.asset_ids) > 10:
                raise HTTPException(422, "massimo 10 immagini di riferimento")
            for aid in body.asset_ids[:10]:
                r = cx.execute("SELECT kind FROM assets WHERE id=?", (aid,)).fetchone()
                if not r:
                    raise HTTPException(404, f"asset di partenza non trovato: {aid}")
                if r["kind"] != "image":
                    raise HTTPException(422, f"l'asset di partenza deve essere un'immagine: {aid}")
    finally:
        cx.close()
    if is_video:
        mode = _video_mode(body)
        # Requisiti per modalità: fail-fast prima di accodare.
        if mode == "i2v":
            if len(body.asset_ids) != 1:
                raise HTTPException(422, "immagine → video richiede esattamente 1 immagine di partenza")
            asset_ids = body.asset_ids[:1]
            w, h = _norm_wh(body.width or 1344, body.height or 768, _VIDEO_AREA_CAP_PX)
        elif mode == "first_last":
            if len(body.asset_ids) != 2:
                raise HTTPException(422, "primo/ultimo frame richiede esattamente 2 immagini")
            asset_ids = body.asset_ids[:2]
            w, h = _norm_wh(body.width or 1344, body.height or 768, _VIDEO_AREA_CAP_PX)
        elif mode == "ref2va":
            if not 1 <= len(body.asset_ids) <= 4:
                raise HTTPException(422, "reference → video richiede 1-4 immagini")
            asset_ids = body.asset_ids[:4]
            w, h = _norm_wh(body.width or 1344, body.height or 768, _VIDEO_AREA_CAP_PX)
        elif mode == "t2v":
            if body.asset_ids:
                raise HTTPException(422, "solo testo non usa immagini di partenza")
            asset_ids = []
            w, h = _norm_wh(body.width or 1344, body.height or 768, _VIDEO_AREA_CAP_PX)
        else:  # v2v reframe: output verticale 9:16
            if not body.input_video_asset_id:
                raise HTTPException(422, "video → video richiede un video di partenza")
            if body.asset_ids:
                raise HTTPException(422, "video → video usa input_video_asset_id, non asset_ids")
            cx = db.connect()
            try:
                r = cx.execute("SELECT kind FROM assets WHERE id=?",
                               (body.input_video_asset_id,)).fetchone()
            finally:
                cx.close()
            if not r:
                raise HTTPException(404, "video di partenza non trovato")
            if r["kind"] != "video":
                raise HTTPException(422, "il video di partenza deve essere un video")
            asset_ids = []
            w, h = 768, 1344
        model = body.model or "minimax-h3-turbo-4step"
        prompt = body.prompt.strip()
        preset = VIDEO_MODE_PRESETS[mode]
        steps = body.steps or 4
        seed = body.seed if body.seed is not None else random.randint(0, 2**31 - 1)
        params = {"width": w, "height": h, "steps": steps, "seed": seed,
                  "negative_prompt": video_negative_prompt(preset, body.negative_prompt, body.use_custom_negative_prompt),
                  "style_preset": None,
                  "asset_ids": asset_ids, "video_preset": preset,
                  "video_mode": mode,
                  "input_video_asset_id": body.input_video_asset_id,
                  "duration": body.duration}
        task_type = "video"
    else:
        selected_model = (body.model or "").strip().lower()
        edit_mode = bool(body.asset_ids)
        if selected_model == "dreamlite2":
            if edit_mode and len(body.asset_ids) != 1:
                raise HTTPException(422, "DreamLite2 edit richiede esattamente 1 immagine di partenza")
            model = "dreamlite2"
            image_preset = "dreamlite2_edit" if edit_mode else "dreamlite2_t2i"
        else:
            model = body.model or "qwen-image-2.1-UC-Q4_K_M"
            image_preset = "edit_image" if edit_mode else "create_image"
        prompt = apply_style(body.prompt.strip(), body.style_preset)
        w, h = _norm_wh(body.width, body.height)
        steps = body.steps or 20
        seed = body.seed if body.seed is not None else random.randint(0, 2**31 - 1)
        params = {"width": w, "height": h, "steps": steps, "seed": seed,
                  "negative_prompt": body.negative_prompt, "style_preset": body.style_preset,
                  "asset_ids": body.asset_ids,
                  "image_preset": image_preset}
        task_type = "image"
    cx = db.connect()
    try:
        idem = body.idempotency_key or None
        if idem:
            ex = cx.execute("SELECT * FROM jobs WHERE idempotency_key=?", (idem,)).fetchone()
            if ex:
                return _job_row_to_out(ex)
        jid = db.new_id("job")
        try:
            cx.execute(
                "INSERT INTO jobs(id,task_type,status,engine,model,prompt,params,idempotency_key,created_at,updated_at)"
                " VALUES(?,?,?,?,?,?,?,?,?,?)",
                (jid, task_type, "queued", engine, model, prompt, json.dumps(params),
                 idem, db.now(), db.now()),
            )
            cx.commit()
        except Exception as e:
            if "UNIQUE" in str(e) and idem:
                ex = cx.execute("SELECT * FROM jobs WHERE idempotency_key=?", (idem,)).fetchone()
                if ex:
                    return _job_row_to_out(ex)
            raise
        row = cx.execute("SELECT * FROM jobs WHERE id=?", (jid,)).fetchone()
        return _job_row_to_out(row)
    finally:
        cx.close()


@app.get("/api/v1/jobs", response_model=list[JobOut])
async def list_jobs(limit: int = Query(50, ge=1, le=200), _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        rows = cx.execute("SELECT * FROM jobs ORDER BY created_at DESC LIMIT ?", (limit,)).fetchall()
        return [_job_row_to_out(r) for r in rows]
    finally:
        cx.close()


@app.get("/api/v1/jobs/{jid}", response_model=JobOut)
async def get_job(jid: str, _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        r = cx.execute("SELECT * FROM jobs WHERE id=?", (jid,)).fetchone()
        if not r:
            raise HTTPException(404, "job not found")
        return _job_row_to_out(r)
    finally:
        cx.close()


@app.post("/api/v1/jobs/{jid}/cancel", response_model=JobOut)
async def cancel_job(jid: str, _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        r = cx.execute("SELECT * FROM jobs WHERE id=?", (jid,)).fetchone()
        if not r:
            raise HTTPException(404, "job not found")
        if r["status"] in ("completed", "failed", "cancelled"):
            return _job_row_to_out(r)
        if r["status"] == "queued":
            # Mai partito: cancellazione immediata, niente interrupt.
            cx.execute("UPDATE jobs SET status='cancelled', updated_at=? WHERE id=?", (db.now(), jid))
            cx.commit()
        else:
            # running/preparing: il worker vede 'cancelling', fa /interrupt e flippa a cancelled.
            cx.execute("UPDATE jobs SET status='cancelling', updated_at=? WHERE id=?", (db.now(), jid))
            cx.commit()
        return _job_row_to_out(cx.execute("SELECT * FROM jobs WHERE id=?", (jid,)).fetchone())
    finally:
        cx.close()


@app.get("/api/v1/events")
async def events(_: None = Depends(require_auth)):
    async def gen():
        # Solo eventi nuovi: senza seed si ri-trasmetteva tutta la storia
        # (e l'app faceva 2 richieste per ogni evento vecchio).
        last = db.now()
        beats = 0
        try:
            while True:
                # Connessione breve per ciclo: niente handle aperti per ore.
                cx = db.connect()
                try:
                    rows = cx.execute(
                        "SELECT id,status,updated_at FROM jobs WHERE updated_at>? ORDER BY updated_at LIMIT 50",
                        (last,)).fetchall()
                finally:
                    cx.close()
                for r in rows:
                    last = max(last, r["updated_at"])
                    yield f"data: {json.dumps({'id': r['id'], 'status': r['status']})}\n\n"
                # Heartbeat ogni ~15s: tiene viva la SSE dietro proxy/timeout NAT.
                beats += 1
                if beats >= 7:
                    yield ": ping\n\n"
                    beats = 0
                await asyncio.sleep(2.0)
        except asyncio.CancelledError:
            pass
    # no-cache/no-buffer: i proxy intermedi (es. tailscale serve) non devono
    # accumulare gli eventi, altrimenti l'app li vede in ritardo o mai.
    return StreamingResponse(
        gen(), media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no", "Connection": "keep-alive"},
    )


@app.post("/api/v1/assets/upload")
async def upload_asset(f: UploadFile = File(...), _: None = Depends(require_auth)):
    # Streaming su disco con cap: mai tutto in RAM (DoS concorrente).
    limit = MAX_UPLOAD_MB * 1024 * 1024
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    staging = ASSETS_DIR / (safe_name(db.new_id("upl")) + ".part")
    total = 0
    head = b""
    try:
        with open(staging, "wb") as fh:
            while True:
                chunk = await f.read(1024 * 1024)
                if not chunk:
                    break
                total += len(chunk)
                if total > limit:
                    raise HTTPException(413, f"file oltre {MAX_UPLOAD_MB} MB")
                if len(head) < 16:
                    head = (head + chunk)[:16]
                fh.write(chunk)
    except Exception:
        # Qualsiasi errore (413, OSError disco, client drop): niente .part orfani.
        try:
            staging.unlink()
        except OSError:
            pass
        raise
    if total == 0:
        try:
            staging.unlink()
        except OSError:
            pass
        raise HTTPException(422, "file vuoto")
    if head.startswith(b"\xff\xd8\xff"):
        ext = ".jpg"
    elif head.startswith(b"\x89PNG"):
        ext = ".png"
    elif head.startswith(b"RIFF") and total >= 12 and head[8:12] == b"WEBP":
        ext = ".webp"
    else:
        try:
            staging.unlink()
        except OSError:
            pass
        raise HTTPException(415, "solo JPEG/PNG/WebP")
    # Header valido non basta: un JPEG troncato passerebbe e resterebbe in
    # libreria senza dimensioni né thumbnail. verify() lo blocca subito.
    try:
        from PIL import Image as _I
        with _I.open(staging) as _im:
            _im.verify()
    except Exception:
        try:
            staging.unlink()
        except OSError:
            pass
        raise HTTPException(422, "immagine non decodificabile")
    # Upload indicizzati: diventano subito elementi di libreria (job_id NULL),
    # usabili come start frame / riferimento.
    aid = db.new_id("ast")
    rel = safe_name(aid) + ext
    dest = (ASSETS_DIR / rel).resolve()
    assert dest.is_relative_to(ASSETS_DIR.resolve()), "path traversal blocked"
    staging.replace(dest)
    w = h = None
    try:
        from PIL import Image as _I
        with _I.open(dest) as _im:
            w, h = _im.size
    except Exception:
        pass
    cx = db.connect()
    try:
        cx.execute(
            "INSERT INTO assets(id,kind,rel_path,job_id,width,height,created_at) VALUES(?,?,?,?,?,?,?)",
            (aid, "image", rel, None, w, h, db.now()),
        )
        cx.commit()
    finally:
        cx.close()
    await asyncio.to_thread(make_thumb, dest, aid)
    return {"asset_upload_id": aid, "asset_id": aid, "path": rel, "bytes": total}


@app.get("/api/v1/assets", response_model=list[AssetOut])
async def list_assets(kind: str | None = None, favorite: bool = False,
                      limit: int = Query(500, ge=1, le=2000),
                      _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        asset_select = "SELECT a.*, j.prompt AS prompt FROM assets a LEFT JOIN jobs j ON j.id=a.job_id"
        if favorite and kind:
            rows = cx.execute(
                asset_select + " JOIN favorites f ON f.asset_id=a.id "
                "WHERE a.kind=? ORDER BY a.created_at DESC LIMIT ?", (kind, limit)).fetchall()
        elif favorite:
            rows = cx.execute(
                asset_select + " JOIN favorites f ON f.asset_id=a.id "
                "ORDER BY a.created_at DESC LIMIT ?", (limit,)).fetchall()
        elif kind:
            rows = cx.execute(
                asset_select + " WHERE a.kind=? ORDER BY a.created_at DESC LIMIT ?",
                (kind, limit)).fetchall()
        else:
            rows = cx.execute(
                asset_select + " ORDER BY a.created_at DESC LIMIT ?", (limit,)).fetchall()
        out = []
        for r in rows:
            out.append(_asset_row_to_out(r))
        return out
    finally:
        cx.close()


def _asset_row_to_out(r) -> AssetOut:
    try:
        duration = r["duration"]
    except (IndexError, KeyError):
        duration = None
    try:
        prompt = r["prompt"] or ""
    except (IndexError, KeyError):
        prompt = ""
    # URL sempre presente per immagini/video: se il thumb manca, l'endpoint
    # lo rigenera (prima il client non lo chiamava mai e restava senza).
    th = f"/api/v1/assets/{r['id']}/thumbnail" if r["kind"] in ("image", "video") else None
    return AssetOut(id=r["id"], kind=r["kind"], path=f"/api/v1/assets/{r['id']}/download",
                    thumb=th, job_id=r["job_id"], width=r["width"], height=r["height"],
                    duration=duration, created_at=db.iso(r["created_at"]), prompt=prompt)


@app.get("/api/v1/assets/{aid}", response_model=AssetOut)
async def get_asset(aid: str, _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        r = cx.execute(
            "SELECT a.*, j.prompt AS prompt FROM assets a "
            "LEFT JOIN jobs j ON j.id=a.job_id WHERE a.id=?", (aid,)).fetchone()
        if not r:
            raise HTTPException(404, "asset not found")
        return _asset_row_to_out(r)
    finally:
        cx.close()


def _asset_path(aid: str) -> Path:
    cx = db.connect()
    try:
        r = cx.execute("SELECT * FROM assets WHERE id=?", (aid,)).fetchone()
        if not r:
            raise HTTPException(404, "asset not found")
        return ASSETS_DIR / safe_name(r["rel_path"])
    finally:
        cx.close()


@app.get("/api/v1/assets/{aid}/download")
async def download_asset(aid: str, _: None = Depends(require_auth)):
    p = _asset_path(aid)
    if not p.is_file() or p.is_symlink():
        raise HTTPException(404, "file missing")
    return FileResponse(str(p))


@app.get("/api/v1/assets/{aid}/thumbnail")
async def thumb_asset(aid: str, _: None = Depends(require_auth)):
    t = THUMBS_DIR / (safe_name(aid) + ".jpg")
    if not t.is_file() or t.is_symlink():
        src = _asset_path(aid)
        if not src.is_file() or src.is_symlink():
            raise HTTPException(404, "file missing")
        cx = db.connect()
        try:
            r = cx.execute("SELECT kind FROM assets WHERE id=?", (aid,)).fetchone()
        finally:
            cx.close()
        if r and r["kind"] == "video":
            t2 = await asyncio.to_thread(video_thumb, src, aid)
        else:
            t2 = await asyncio.to_thread(make_thumb, src, aid)
        if not t2:
            raise HTTPException(404, "no thumbnail")
        t = t2
    return FileResponse(str(t), media_type="image/jpeg")


# ---------- Libreria media condivisa con Hermes Hub ----------
# Stessa cartella (/browse di Hub): ~/.hermes/hub_uploads, con sottocartelle.
# Foto e video. Jail rigido: nessun path assoluto, nessun .., nessun symlink.

_LIB_IMG_EXT = {".png", ".jpg", ".jpeg", ".webp"}
_LIB_VIDEO_EXT = {".mp4", ".webm", ".mov", ".mkv", ".m4v", ".avi"}
_LIB_MEDIA_EXT = _LIB_IMG_EXT | _LIB_VIDEO_EXT
_LIB_MIME = {
    ".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".webp": "image/webp",
    ".mp4": "video/mp4", ".webm": "video/webm", ".mov": "video/quicktime",
    ".mkv": "video/x-matroska", ".m4v": "video/x-m4v", ".avi": "video/x-msvideo",
}
_LIB_VIDEO_MAX_MB = 500


def _library_clean(rel: str) -> str:
    parts = []
    for seg in (rel or "").replace("\\", "/").split("/"):
        if seg in ("", ".", "~"):
            continue
        if seg == ".." or seg.startswith("."):
            raise HTTPException(400, "percorso non valido")
        parts.append(seg)
    return "/".join(parts)


def _library_path(rel: str) -> Path:
    cand = (LIBRARY_ROOT / _library_clean(rel)).resolve()
    if not cand.is_relative_to(LIBRARY_ROOT):
        raise HTTPException(403, "fuori dalla libreria")
    return cand


@app.get("/api/v1/library", response_model=LibraryOut)
async def library_browse(path: str = "", _: None = Depends(require_auth)):
    rel = _library_clean(path)
    d = _library_path(rel)
    if not d.is_dir():
        raise HTTPException(404, "cartella non trovata")
    dirs: list[LibraryEntry] = []
    files: list[LibraryEntry] = []
    try:
        for e in d.iterdir():
            if e.name.startswith(".") or e.name == "__pycache__" or e.is_symlink():
                continue
            child = f"{rel}/{e.name}" if rel else e.name
            try:
                if e.is_dir():
                    dirs.append(LibraryEntry(name=e.name, kind="dir", path=child))
                elif e.is_file() and e.suffix.lower() in _LIB_MEDIA_EXT:
                    st = e.stat()
                    kind = "video" if e.suffix.lower() in _LIB_VIDEO_EXT else "image"
                    files.append(LibraryEntry(
                        name=e.name, kind=kind, path=child,
                        size_bytes=st.st_size, modified_at=st.st_mtime))
            except OSError:
                continue
    except OSError as e:
        raise HTTPException(500, f"lettura libreria fallita: {e}")
    dirs.sort(key=lambda x: x.name.lower())
    files.sort(key=lambda x: x.modified_at, reverse=True)
    parent = None if not rel else "/".join(rel.split("/")[:-1])
    return LibraryOut(root=str(LIBRARY_ROOT), path=rel, parent=parent,
                      dirs=dirs[:100], files=files[:200])


@app.get("/api/v1/library/file")
async def library_file(path: str = Query(...), _: None = Depends(require_auth)):
    f = _library_path(path)
    if not f.is_file() or f.is_symlink() or f.suffix.lower() not in _LIB_MEDIA_EXT:
        raise HTTPException(404, "file non trovato")
    media = _LIB_MIME.get(f.suffix.lower()) or mimetypes.guess_type(f.name)[0] or "application/octet-stream"
    return FileResponse(str(f), media_type=media)


@app.post("/api/v1/library/import", response_model=AssetOut)
async def library_import(body: LibraryImport, _: None = Depends(require_auth)):
    src = _library_path(body.path)
    ext = src.suffix.lower()
    if not src.is_file() or src.is_symlink() or ext not in _LIB_MEDIA_EXT:
        raise HTTPException(404, "file non trovato")
    is_video = ext in _LIB_VIDEO_EXT
    limit_mb = _LIB_VIDEO_MAX_MB if is_video else MAX_UPLOAD_MB
    if src.stat().st_size > limit_mb * 1024 * 1024:
        raise HTTPException(413, f"file oltre {limit_mb} MB")

    def _digest() -> str:
        h = hashlib.sha256()
        with open(src, "rb") as fh:
            for chunk in iter(lambda: fh.read(1024 * 1024), b""):
                h.update(chunk)
        return h.hexdigest()

    digest = await asyncio.to_thread(_digest)
    rel = f"lib_{digest[:20]}{ext}"
    cx = db.connect()
    try:
        ex = cx.execute("SELECT * FROM assets WHERE rel_path=?", (rel,)).fetchone()
        if ex:
            return _asset_row_to_out(ex)
        dest = (ASSETS_DIR / safe_name(rel)).resolve()
        if not dest.is_relative_to(ASSETS_DIR.resolve()):
            raise HTTPException(400, "percorso non valido")
        dest.parent.mkdir(parents=True, exist_ok=True)
        import shutil as _sh
        await asyncio.to_thread(_sh.copyfile, src, dest)
        aid = db.new_id("ast")
        w = h = None
        duration = None
        if is_video:
            meta = await asyncio.to_thread(probe_video, dest)
            w, h, duration = meta.get("width"), meta.get("height"), meta.get("duration")
        else:
            try:
                from PIL import Image as _I
                with _I.open(dest) as im:
                    w, h = im.size
            except Exception:
                pass
        try:
            cx.execute(
                "INSERT INTO assets(id,kind,rel_path,job_id,width,height,duration,created_at) "
                "VALUES(?,?,?,?,?,?,?,?)",
                (aid, "video" if is_video else "image", rel, None, w, h, duration, db.now()),
            )
            cx.commit()
            row = cx.execute("SELECT * FROM assets WHERE id=?", (aid,)).fetchone()
        except Exception:
            # Import concorrente dello stesso file: l'indice univoco vince.
            cx.rollback()
            row = cx.execute("SELECT * FROM assets WHERE rel_path=?", (rel,)).fetchone()
            if row is None:
                raise
            aid = row["id"]
    finally:
        cx.close()
    if is_video:
        await asyncio.to_thread(video_thumb, dest, aid)
    else:
        await asyncio.to_thread(make_thumb, dest, aid)
    return _asset_row_to_out(row)


@app.post("/api/v1/assets/{aid}/favorite")
async def fav_asset(aid: str, on: bool = True, _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        ex = cx.execute("SELECT 1 FROM assets WHERE id=?", (aid,)).fetchone()
        if not ex:
            raise HTTPException(404, "asset not found")
        if on:
            cx.execute("INSERT OR IGNORE INTO favorites(asset_id) VALUES(?)", (aid,))
        else:
            cx.execute("DELETE FROM favorites WHERE asset_id=?", (aid,))
        cx.commit()
        return {"ok": True, "favorite": on}
    finally:
        cx.close()


@app.delete("/api/v1/assets/{aid}")
async def delete_asset(aid: str, _: None = Depends(require_auth)):
    """Elimina asset + file + thumbnail + riferimenti (preferiti, progetti).

    Conservativa altrove: i job restano (outputs punta a id rimossi),
    nessun output utente viene toccato senza questa chiamata esplicita.
    """
    cx = db.connect()
    try:
        r = cx.execute("SELECT * FROM assets WHERE id=?", (aid,)).fetchone()
        if not r:
            raise HTTPException(404, "asset not found")
        rel = r["rel_path"]
        cx.execute("DELETE FROM favorites WHERE asset_id=?", (aid,))
        cx.execute("DELETE FROM project_assets WHERE asset_id=?", (aid,))
        cx.execute("DELETE FROM assets WHERE id=?", (aid,))
        cx.commit()
    finally:
        cx.close()
    # File system dopo il commit DB: mai orfani in DB se il disco fallisce.
    try:
        p = (ASSETS_DIR / safe_name(rel))
        if p.is_file():
            p.unlink()
    except OSError:
        pass
    try:
        t = THUMBS_DIR / (safe_name(aid) + ".jpg")
        if t.is_file():
            t.unlink()
    except OSError:
        pass
    return {"ok": True, "deleted": aid}


@app.post("/api/v1/maintenance/prune", response_model=PruneOut)
async def prune(body: PruneIn, _: None = Depends(require_auth)):
    """Pulizia conservativa: job terminali vecchi + file orfani vecchi.

    Mai toccati: job attivi (queued/preparing/running/cancelling), asset noti,
    thumbnail, progetti. Gli asset restano anche se il job che li ha creati
    viene potato (provenienza via job_id conservata nella riga asset).
    """
    import time as _time
    statuses = ["failed", "cancelled"]
    if body.include_completed:
        statuses.append("completed")
    # Grazia minima 1h comunque: un job appena fallito resta leggibile in app.
    cutoff = db.now() - max(body.older_than_days * 86400, 3600)
    deleted_jobs = 0
    cx = db.connect()
    try:
        ph = ",".join("?" for _ in statuses)
        rows = cx.execute(
            f"SELECT id FROM jobs WHERE status IN ({ph}) AND updated_at < ? LIMIT ?",
            (*statuses, cutoff, body.limit)).fetchall()
        for (jid,) in rows:
            cx.execute("DELETE FROM jobs WHERE id=?", (jid,))
            deleted_jobs += 1
        cx.commit()
    finally:
        cx.close()
    deleted_uploads = 0
    freed = 0
    ucut = _time.time() - body.prune_uploads_older_than_days * 86400
    cx = db.connect()
    try:
        known = {r[0] for r in cx.execute("SELECT rel_path FROM assets").fetchall()}
    finally:
        cx.close()
    # Orfani veri: file in assets dir senza riga DB (upload interrotti,
    # copie fallite) e staging lasciato da un crash. Gli asset noti restano.
    roots = [ASSETS_DIR, STAGING_DIR]
    for root in roots:
        try:
            entries = list(root.iterdir())
        except OSError:
            continue
        for p in entries:
            try:
                if not p.is_file() or p.is_symlink() or p.stat().st_mtime >= ucut:
                    continue
                if root == ASSETS_DIR and p.name in known:
                    continue
                freed += p.stat().st_size
                p.unlink()
                deleted_uploads += 1
            except OSError:
                continue
    return PruneOut(deleted_jobs=deleted_jobs, deleted_uploads=deleted_uploads, freed_bytes=freed)


@app.get("/api/v1/projects", response_model=list[ProjectOut])
async def list_projects(_: None = Depends(require_auth)):
    cx = db.connect()
    try:
        out = []
        for r in cx.execute("SELECT * FROM projects ORDER BY created_at DESC").fetchall():
            aids = [x["asset_id"] for x in cx.execute(
                "SELECT asset_id FROM project_assets WHERE project_id=?", (r["id"])) .fetchall()]
            out.append(ProjectOut(id=r["id"], name=r["name"], created_at=db.iso(r["created_at"]), asset_ids=aids))
        return out
    finally:
        cx.close()


@app.post("/api/v1/projects", response_model=ProjectOut, status_code=201)
async def create_project(body: ProjectIn, _: None = Depends(require_auth)):
    name = body.name.strip()
    if not name:
        raise HTTPException(422, "nome progetto vuoto")
    cx = db.connect()
    try:
        pid = db.new_id("prj")
        ts = db.now()
        cx.execute("INSERT INTO projects(id,name,created_at) VALUES(?,?,?)", (pid, name, ts))
        cx.commit()
        return ProjectOut(id=pid, name=name, created_at=db.iso(ts), asset_ids=[])
    finally:
        cx.close()


@app.post("/api/v1/projects/{pid}/assets/{aid}")
async def add_to_project(pid: str, aid: str, _: None = Depends(require_auth)):
    cx = db.connect()
    try:
        if not cx.execute("SELECT 1 FROM projects WHERE id=?", (pid,)).fetchone():
            raise HTTPException(404, "project not found")
        if not cx.execute("SELECT 1 FROM assets WHERE id=?", (aid,)).fetchone():
            raise HTTPException(404, "asset not found")
        cx.execute("INSERT OR IGNORE INTO project_assets(project_id,asset_id) VALUES(?,?)", (pid, aid))
        cx.commit()
        return {"ok": True}
    finally:
        cx.close()
