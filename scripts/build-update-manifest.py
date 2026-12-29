#!/usr/bin/env python3
"""
Builds `zelvo-update-manifest.json` and generates ZLP1 binary delta patches (`*.zpatch`)
against the previous 2 published GitHub Releases for arm64-v8a, armeabi-v7a, and universal APKs.

Run on GitHub Actions CI after `assembleRelease` copies APKs into `release_dir`:
  python3 scripts/build-update-manifest.py <release_dir> <version> <version_code> <repo>
"""
import hashlib
import json
import os
import subprocess
import sys
import tempfile

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PATCH_SCRIPT = os.path.join(SCRIPT_DIR, "make-delta-patch.py")

ABI_FILES = [
    ("arm64-v8a", "ZELVO-arm64.apk", "arm64"),
    ("armeabi-v7a", "ZELVO-armv7.apk", "armv7"),
    ("universal", "ZELVO.apk", "universal"),
]


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def list_recent_releases(repo: str, current_tag: str, limit: int = 2) -> list[str]:
    try:
        out = subprocess.check_output(
            ["gh", "release", "list", "--repo", repo, "--limit", "6", "--json", "tagName,isDraft,isPrerelease"],
            text=True,
            stderr=subprocess.DEVNULL,
        )
        items = json.loads(out)
        tags = []
        for it in items:
            if it.get("isDraft") or it.get("isPrerelease"):
                continue
            t = it.get("tagName", "").strip()
            if t and t != current_tag:
                tags.append(t)
            if len(tags) >= limit:
                break
        return tags
    except Exception as e:
        print(f"Notice: could not list prior releases ({e}); shipping Slim APKs without delta patches.")
        return []


def main() -> int:
    if len(sys.argv) < 5:
        print("Usage: build-update-manifest.py <release_dir> <version> <version_code> <repo>", file=sys.stderr)
        return 2

    release_dir = sys.argv[1]
    version = sys.argv[2].lstrip("vV")
    version_code = int(sys.argv[3])
    repo = sys.argv[4]
    tag = f"v{version}"
    base_url = f"https://github.com/{repo}/releases/download/{tag}"

    apks_meta: dict[str, dict] = {}
    new_apk_paths: dict[str, str] = {}
    for abi, fname, _short in ABI_FILES:
        fpath = os.path.join(release_dir, fname)
        if os.path.isfile(fpath):
            apks_meta[abi] = {
                "url": f"{base_url}/{fname}",
                "size": os.path.getsize(fpath),
                "sha256": sha256_file(fpath),
            }
            new_apk_paths[abi] = fpath

    patches_meta: list[dict] = []
    prior_tags = list_recent_releases(repo, tag, limit=2)
    print(f"Building delta patches for {tag} (code {version_code}) against prior releases: {prior_tags}")

    with tempfile.TemporaryDirectory(prefix="zelvo_prev_") as tmpdir:
        for prev_tag in prior_tags:
            prev_dir = os.path.join(tmpdir, prev_tag)
            os.makedirs(prev_dir, exist_ok=True)
            for abi, fname, short in ABI_FILES:
                if abi not in new_apk_paths:
                    continue
                try:
                    subprocess.check_call(
                        ["gh", "release", "download", prev_tag, "--repo", repo, "--pattern", fname, "--dir", prev_dir],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                    )
                except Exception:
                    continue
                old_path = os.path.join(prev_dir, fname)
                if not os.path.isfile(old_path):
                    continue

                new_path = new_apk_paths[abi]
                safe_prev = prev_tag.lstrip("vV").replace(".", "_")
                patch_name = f"patch-{safe_prev}-to-{version.replace('.', '_')}-{short}.zpatch"
                patch_path = os.path.join(release_dir, patch_name)
                try:
                    subprocess.check_call([sys.executable, PATCH_SCRIPT, old_path, new_path, patch_path])
                    psize = os.path.getsize(patch_path)
                    nsize = os.path.getsize(new_path)
                    # Only publish patch if it saves at least 25% bandwidth vs downloading the Slim APK
                    if psize < int(nsize * 0.75):
                        patches_meta.append(
                            {
                                "fromVersion": prev_tag.lstrip("vV"),
                                "abi": abi,
                                "baseSha256": sha256_file(old_path),
                                "targetSha256": apks_meta[abi]["sha256"],
                                "targetSize": nsize,
                                "patchUrl": f"{base_url}/{patch_name}",
                                "patchSize": psize,
                            }
                        )
                    else:
                        print(f"Skipping {patch_name}: patch ({psize}) >= 75% of target ({nsize})")
                        os.remove(patch_path)
                except Exception as err:
                    print(f"Warning: patch generation failed for {prev_tag}/{fname}: {err}")
                    if os.path.exists(patch_path):
                        os.remove(patch_path)

    manifest = {
        "app": "ZELVO",
        "version": version,
        "versionCode": version_code,
        "apks": apks_meta,
        "patches": patches_meta,
    }
    manifest_path = os.path.join(release_dir, "zelvo-update-manifest.json")
    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
    print(f"Wrote {manifest_path} with {len(apks_meta)} APKs and {len(patches_meta)} delta patches.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
