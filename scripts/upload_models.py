"""
Mirror PocketRAG's catalog .task files into your own Hugging Face repo.

Usage:
    pip install huggingface_hub requests tqdm
    set HF_TOKEN=<your_new_write_token>     (Windows)   or `export` on bash
    python scripts/upload_models.py                       # all models
    python scripts/upload_models.py gemma3-1b-int4 phi4-mini-q8   # selected
"""
from __future__ import annotations

import os
import sys
from pathlib import Path

import requests
from huggingface_hub import HfApi
from tqdm import tqdm

REPO_ID = "SharadhNaiduTrains/PocketRag"

# Keep in sync with core/ai/.../ModelCatalog.kt -- (target filename in YOUR repo, upstream URL, approx MB).
# Verified live on 2026-05-19 against the litert-community / google HF orgs.
MODELS: dict[str, tuple[str, str, int]] = {
    "gemma3-1b-int4": (
        "gemma3-1b-int4.task",
        "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.task",
        555,
    ),
    "gemma2-2b-q8": (
        "gemma2-2b-q8.task",
        "https://huggingface.co/litert-community/Gemma2-2B-IT/resolve/main/gemma2_q8_multi-prefill-seq_ekv1280.task",
        2500,
    ),
    "phi4-mini-q8": (
        "phi4-mini-q8.task",
        "https://huggingface.co/litert-community/Phi-4-mini-instruct/resolve/main/phi4_q8_ekv1280.task",
        3800,
    ),
    "qwen25-1_5b-q8": (
        "qwen25-1_5b-q8.task",
        "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_seq128_q8_ekv1280.task",
        1600,
    ),
    "gemma3n-e2b": (
        "gemma3n-e2b-int4.task",
        "https://huggingface.co/google/gemma-3n-E2B-it-litert-preview/resolve/main/gemma-3n-E2B-it-int4.task",
        3100,
    ),
}

CACHE_DIR = Path(__file__).resolve().parent.parent / "models_cache"


def download(url: str, dest: Path, expected_mb: int) -> None:
    if dest.exists():
        size_mb = dest.stat().st_size / (1024 * 1024)
        if size_mb > expected_mb * 0.9:
            print(f"  --> already cached ({size_mb:.0f} MB)")
            return
    dest.parent.mkdir(parents=True, exist_ok=True)
    token = os.environ.get("HF_TOKEN")
    headers = {"User-Agent": "pocketrag-mirror/1.0"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    with requests.get(url, stream=True, headers=headers) as r:
        if r.status_code in (401, 403):
            raise SystemExit(
                f"  FAIL {r.status_code}: this model is license-gated upstream. "
                f"Visit {url} once in a browser to accept the license, then retry."
            )
        r.raise_for_status()
        total = int(r.headers.get("Content-Length", 0))
        with open(dest, "wb") as f, tqdm(total=total, unit="B", unit_scale=True, desc=dest.name) as bar:
            for chunk in r.iter_content(chunk_size=1 << 16):
                f.write(chunk)
                bar.update(len(chunk))


def main(selected: list[str]) -> None:
    token = os.environ.get("HF_TOKEN")
    if not token:
        raise SystemExit("Set HF_TOKEN to a write token from https://huggingface.co/settings/tokens")

    api = HfApi(token=token)
    existing = set(api.list_repo_files(REPO_ID, repo_type="model"))

    keys = selected or list(MODELS.keys())
    for key in keys:
        if key not in MODELS:
            print(f"! Unknown model id: {key} -- known: {', '.join(MODELS)}")
            continue
        target_name, url, mb = MODELS[key]
        if target_name in existing:
            print(f"== {target_name}: already in {REPO_ID}, skipping.")
            continue
        local = CACHE_DIR / target_name
        print(f"\n> {key}: downloading {mb} MB from upstream ...")
        download(url, local, mb)
        print(f"  --> uploading to {REPO_ID}/{target_name} ...")
        api.upload_file(
            path_or_fileobj=str(local),
            path_in_repo=target_name,
            repo_id=REPO_ID,
            repo_type="model",
            commit_message=f"Add {target_name} for PocketRAG",
        )
        print(f"  OK uploaded {target_name}")

    print("\nDone.")


if __name__ == "__main__":
    main(sys.argv[1:])
