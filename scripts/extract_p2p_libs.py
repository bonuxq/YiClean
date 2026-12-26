#!/usr/bin/env python3
"""
Extract the 4 minimal P2P native libraries required by YiClean from an official
Yi Home APK or XAPK package (no bundled proprietary blobs needed in Git).

Usage:
    python scripts/extract_p2p_libs.py path/to/yihome.xapk
    python scripts/extract_p2p_libs.py path/to/config.arm64_v8a.apk --abi arm64-v8a
"""

import argparse
import io
import pathlib
import sys
import zipfile

REQUIRED_LIBS = {
    "libPPPP_API.so",
    "libIOTCAPIs.so",
    "libAVAPIs.so",
    "libsCHL.so",
}


def extract_from_zip(zf: zipfile.ZipFile, abi: str, out_dir: pathlib.Path, found: set[str]) -> None:
    prefix = f"lib/{abi}/"
    for name in zf.namelist():
        if name.startswith(prefix):
            basename = pathlib.PurePosixPath(name).name
            if basename in REQUIRED_LIBS and basename not in found:
                out_dir.mkdir(parents=True, exist_ok=True)
                target = out_dir / basename
                with zf.open(name) as src, open(target, "wb") as dst:
                    dst.write(src.read())
                found.add(basename)
                print(f"  [OK] {basename} -> {target} ({target.stat().st_size:,} bytes)")
        elif name.lower().endswith(".apk"):
            # XAPK / APKS bundle containing split APKs (e.g. config.arm64_v8a.apk)
            with zf.open(name) as nested_bytes:
                buf = io.BytesIO(nested_bytes.read())
                try:
                    with zipfile.ZipFile(buf) as nested_zf:
                        extract_from_zip(nested_zf, abi, out_dir, found)
                except zipfile.BadZipFile:
                    continue


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Extract minimal Yi Home P2P native libraries for YiClean."
    )
    parser.add_argument("package", type=pathlib.Path, help="Path to official Yi Home .apk or .xapk")
    parser.add_argument("--abi", default="arm64-v8a", help="Android ABI (default: arm64-v8a)")
    parser.add_argument(
        "--out",
        type=pathlib.Path,
        default=None,
        help="Destination jniLibs/<abi> directory (default: app/src/main/jniLibs/<abi>)",
    )
    args = parser.parse_args()

    if not args.package.is_file():
        print(f"Error: file not found: {args.package}", file=sys.stderr)
        return 1

    repo_root = pathlib.Path(__file__).resolve().parent.parent
    out_dir = args.out or (repo_root / "app" / "src" / "main" / "jniLibs" / args.abi)
    found: set[str] = set()

    print(f"Scanning {args.package} for ABI '{args.abi}'...")
    with zipfile.ZipFile(args.package, "r") as zf:
        extract_from_zip(zf, args.abi, out_dir, found)

    missing = REQUIRED_LIBS - found
    if missing:
        print(f"Error: missing libraries: {', '.join(sorted(missing))}", file=sys.stderr)
        return 2

    print(f"Done! Extracted all {len(found)} libraries to {out_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
