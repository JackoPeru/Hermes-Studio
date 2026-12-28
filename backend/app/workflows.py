"""Stili prompt per la generazione immagini.

Gli stili sono PROMPT TEMPLATE ONLY (nessun cambio modello): il preset viene
appeso al prompt utente in modo tracciabile. I workflow ComfyUI veri vivono
nel GPU-manager (preset versionati): questo backend non costruisce più
workflow diretti.
"""
from __future__ import annotations

DEFAULT_NEGATIVE = "low quality, blurry, watermark, text, deformed"

H3_NEGATIVE = (
    "different face, different person, generic face, extra people, extra heads, "
    "man visible, deformed face, deformed hands, extra fingers, short hair, "
    "straight hair, lighter skin, blurry, cartoon, text, watermark, standing, full body"
)
H3_REF2VA_NEGATIVE = (
    "two women, two people, duplicate face, different face, extra person, extra heads, "
    "wrong hair, straight hair, blonde hair, lighter skin, deformed face, deformed hands, "
    "extra fingers, blurry, cartoon, text, watermark, wide shot, full body"
)
VIDEO_NEGATIVE_PROMPTS = {
    "journey_video_preview": H3_NEGATIVE,
    "journey_video_preview_chained": H3_NEGATIVE,
    "journey_video_preview_fl": H3_NEGATIVE,
    "journey_video_preview_ref2va": H3_REF2VA_NEGATIVE,
    "journey_video_preview_ref2va_noastro": H3_REF2VA_NEGATIVE,
    "journey_video_t2v": DEFAULT_NEGATIVE + ", extra people, extra heads, deformed hands, extra fingers",
    "journey_video_reframe916": DEFAULT_NEGATIVE + ", cropped face, distorted face, black bars",
}


def video_negative_prompt(preset: str, custom: str | None, use_custom: bool) -> str:
    """Negative prompt del workflow; il flag sblocca solo il valore personalizado."""
    if use_custom and custom and custom.strip():
        return custom.strip()
    if preset in VIDEO_NEGATIVE_PROMPTS:
        return VIDEO_NEGATIVE_PROMPTS[preset]
    if "ref2va" in preset:
        return H3_REF2VA_NEGATIVE
    if preset.startswith("journey_video_"):
        return H3_NEGATIVE
    return DEFAULT_NEGATIVE

# Style presets are PROMPT TEMPLATES ONLY (no model change). Optional: none selected = prompt puro.
STYLE_TEMPLATES = {
    "cinematico": "{p}, cinematic lighting, film still, shallow depth of field",
    "fotografico": "{p}, professional photography, natural light, 50mm lens, high detail",
    "ritratto": "{p}, studio portrait, soft key light, detailed skin, bokeh background",
    "realistico": "{p}, photorealistic, natural light, high detail",
    "anime": "{p}, anime style, cel shaded, vibrant",
    "illustrazione": "{p}, digital illustration, clean lines, rich colors",
    "acquerello": "{p}, watercolor painting, soft washes, paper texture",
    "fumetto": "{p}, comic book art, bold ink lines, halftone shading",
    "fantasy": "{p}, epic fantasy art, painterly, dramatic atmosphere",
    "cyberpunk": "{p}, cyberpunk, neon lights, rain, futuristic city",
    "3d": "{p}, 3D render, octane, soft global illumination, depth of field",
    "noir": "{p}, film noir, high contrast black and white, dramatic shadows",
    "minimale": "{p}, minimalist composition, negative space, clean background",
    "vintage": "{p}, vintage film look, warm grain, faded colors",
}

def apply_style(prompt: str, preset: str | None) -> str:
    if not preset:
        return prompt
    t = STYLE_TEMPLATES.get(preset.lower())
    return t.format(p=prompt) if t else prompt
