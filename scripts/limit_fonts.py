#!/usr/bin/env python3
"""Batasi axis font variable di app/src/main/res/font tanpa membuang glyph.

Butuh fonttools==4.69.1 (versi dikunci supaya keluarannya bisa diulang):

    python3 -m venv /tmp/fontvenv
    /tmp/fontvenv/bin/pip install fonttools==4.69.1
    F=app/src/main/res/font/newsreader_variable.ttf
    /tmp/fontvenv/bin/python scripts/limit_fonts.py "$F" "$F"

Batas dipilih dari nama file masukan. INPUT dan OUTPUT boleh file yang sama.
Font yang sudah dibatasi tidak diproses ulang. Perlu bobot baru di Type.kt di
luar batas ini? Ubah LIMITS, lalu jalankan dari font asli (riwayat git atau
Google Fonts), karena bobot yang sudah dipotong tidak bisa dikembalikan.
"""
import argparse
import shutil
import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

# Rentang (min, max) memotong axis; satu angka menguncinya. Default wght tetap
# 400. opsz dikunci di default-nya karena Android tidak pernah menyetelnya.
LIMITS = {
    "newsreader_variable.ttf": {"wght": (300, 600), "opsz": 18},
    "newsreader_italic_variable.ttf": {"wght": (300, 400), "opsz": 18},
    "jetbrains_mono_variable.ttf": {"wght": (400, 600)},
}


class LimitError(Exception):
    """Font tidak bisa dibatasi tanpa mengubah tampilannya."""


def axes_of(font):
    """Axis font sebagai {tag: (min, default, max)}."""
    return {a.axisTag: (a.minValue, a.defaultValue, a.maxValue) for a in font["fvar"].axes}


def target_axes(axes, limits):
    """Axis yang diharapkan setelah dibatasi; gagal bila default ikut bergeser."""
    target = {}
    for tag, (low, default, high) in axes.items():
        limit = limits.get(tag, (low, high))
        if not isinstance(limit, tuple):
            if limit != default:
                raise LimitError(f"{tag} dikunci di {limit}, padahal default-nya {default}")
            continue
        new_low, new_high = limit
        if not low <= new_low <= default <= new_high <= high:
            raise LimitError(f"batas {tag} {limit} tidak cocok dengan font {(low, default, high)}")
        target[tag] = (new_low, default, new_high)
    missing = [t for t, limit in limits.items() if isinstance(limit, tuple) and t not in axes]
    if missing:
        raise LimitError(f"axis {missing} tidak ada di font")
    return target


def check_glyphs(before, after):
    """Pastikan jumlah glyph, urutannya, dan cmap tidak berubah."""
    if before["maxp"].numGlyphs != after["maxp"].numGlyphs:
        raise LimitError(f"jumlah glyph berubah: {before['maxp'].numGlyphs} -> {after['maxp'].numGlyphs}")
    if before.getGlyphOrder() != after.getGlyphOrder():
        raise LimitError("urutan glyph berubah")
    if cmap_of(before) != cmap_of(after):
        raise LimitError("cmap berubah")


def cmap_of(font):
    """Semua subtabel cmap, termasuk variation selector (format 14)."""
    return [
        (t.platformID, t.platEncID, t.format, t.cmap, getattr(t, "uvsDict", None))
        for t in font["cmap"].tables
    ]


def limit_font(source, output, limits):
    """Tulis `source` yang sudah dibatasi ke `output`. False bila tidak ada yang diubah."""
    # Timestamp dipertahankan supaya masukan yang sama memberi byte yang sama.
    font = TTFont(source, recalcTimestamp=False)
    axes = axes_of(font)
    target = target_axes(axes, limits)
    if target == axes:
        if source.resolve() != output.resolve():
            shutil.copyfile(source, output)
        return False
    # Bawaan instancer menandai glyph sebagai overlap, dan itu mengubah
    # antialias di FreeType. Flag dibiarkan persis seperti aslinya.
    limited = instancer.instantiateVariableFont(
        font, limits, overlap=instancer.OverlapMode.KEEP_AND_DONT_SET_FLAGS
    )
    temporary = output.with_name(output.name + ".tmp")
    try:
        limited.save(temporary)
        saved = TTFont(temporary)
        check_glyphs(TTFont(source), saved)
        if axes_of(saved) != target:
            raise LimitError(f"axis hasil {axes_of(saved)}, seharusnya {target}")
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)
    return True


def main():
    parser = argparse.ArgumentParser(description="Batasi axis font variable tanpa membuang glyph.")
    parser.add_argument("input", type=Path, help=f"salah satu dari: {', '.join(LIMITS)}")
    parser.add_argument("output", type=Path, help="tujuan; boleh sama dengan input")
    args = parser.parse_args()
    limits = LIMITS.get(args.input.name)
    if limits is None:
        parser.error(f"tidak ada batas untuk {args.input.name}")
    size_before = args.input.stat().st_size
    try:
        changed = limit_font(args.input, args.output, limits)
    except LimitError as error:
        sys.exit(f"gagal membatasi {args.input}: {error}")
    status = "dibatasi" if changed else "sudah dibatasi"
    print(f"{args.input.name}: {status}, {size_before} -> {args.output.stat().st_size} byte")


if __name__ == "__main__":
    main()
