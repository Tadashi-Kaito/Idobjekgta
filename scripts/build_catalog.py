#!/usr/bin/env python3
"""
Fetch the public GTA SA / SA-MP object index and its preview images, then pack
the result into local WebP sprite atlases. The resulting APK has no network
permission and never requests remote content at runtime.
"""
import concurrent.futures
import json
import os
import re
import sys
import time
from pathlib import Path
from urllib.parse import urljoin

import requests
from bs4 import BeautifulSoup
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSET_DIR = ROOT / "app" / "src" / "main" / "assets"
PREVIEW_DIR = ASSET_DIR / "previews"
BASE = "https://gtamidori.com/objects"
IMAGE_PATTERN = re.compile(r"/models/v1/objects/images/[^/]+/(\d+)\.([a-f0-9]+)\.(webp|png|jpg)", re.I)
TILE = 80
ATLAS_SIDE = 8
PER_ATLAS = ATLAS_SIDE * ATLAS_SIDE
HEADERS = {
    "User-Agent": "DamzObjectID/1.0 (offline catalog build; attribution: gtamidori.com)",
    "Accept": "text/html,application/xhtml+xml,image/webp,*/*",
}

def clean_name(text):
    text = re.sub(r"\s+", " ", text or "").strip()
    return text.strip(" ·|\t\r\n")

def is_lod_model(name, card_text="", alt_text="", title_text=""):
    """
    Detect explicit LOD markers in the model name or its source card metadata.
    Handles common forms such as tree_lod, tree-LOD, treeLOD, and standalone LOD.
    """
    combined = " ".join((name or "", card_text or "", alt_text or "", title_text or ""))
    return bool(
        re.search(r"(?:^|[\s_-])lod(?:$|[\s_-])", combined, re.I)
        or re.search(r"lod$", (name or "").strip(), re.I)
    )

def scrape_page(url):
    response = requests.get(url, headers=HEADERS, timeout=35)
    response.raise_for_status()
    soup = BeautifulSoup(response.text, "html.parser")
    entries = []
    seen = set()

    for img in soup.find_all("img"):
        src = img.get("src") or img.get("data-src") or img.get("data-original")
        if not src:
            continue
        match = IMAGE_PATTERN.search(src)
        if not match:
            continue
        model_id = int(match.group(1))
        if model_id in seen:
            continue
        seen.add(model_id)

        chosen_text = ""
        node = img
        for _ in range(9):
            if node is None:
                break
            txt = clean_name(node.get_text(" ", strip=True))
            if re.search(r"(?<!\d)" + str(model_id) + r"(?!\d)", txt):
                chosen_text = txt
                # The first/nearest container containing its own ID is the card.
                if len(txt) <= 220:
                    break
            node = node.parent

        tokens = chosen_text.split()
        name = ""
        category = "Lainnya"
        if str(model_id) in tokens:
            idx = tokens.index(str(model_id))
            tail = [t for t in tokens[idx + 1:] if t.lower() not in ("image", "details", "copy")]
            if tail:
                category = tail[0].replace("·", "").strip()
                if category.lower() in ("image", "details", "copy"):
                    category = "Lainnya"
                name = tail[-1]
        if not name:
            alt = clean_name(img.get("alt", ""))
            title = clean_name(img.get("title", ""))
            fallback = alt if alt and alt.lower() not in ("image", "object") else title
            name = fallback or ("model_" + str(model_id))
        name = clean_name(name)
        if not name:
            name = "model_" + str(model_id)

        alt_text = clean_name(img.get("alt", ""))
        title_text = clean_name(img.get("title", ""))
        entries.append({
            "id": model_id,
            "name": name,
            "category": category or "Lainnya",
            "lod": is_lod_model(name, chosen_text, alt_text, title_text),
            "image_url": urljoin("https://gtamidori.com", src.split()[0]),
        })

    return entries, len(response.text), response.url

def get_page_count(html):
    match = re.search(r"Page\s+\d+\s+of\s+(\d+)", BeautifulSoup(html, "html.parser").get_text(" ", strip=True), re.I)
    return int(match.group(1)) if match else None

def fetch_samp_ids():
    samp_ids = set()
    first_url = BASE + "?group=SA%3AMP&page=1"
    try:
        first, _, _ = scrape_page(first_url)
        samp_ids.update(item["id"] for item in first)
        # The SA-MP category is currently 24 pages. Read its own page count as
        # a safeguard in case the source list changes.
        count_resp = requests.get(first_url, headers=HEADERS, timeout=35)
        pages = get_page_count(count_resp.text) or 24
        for page in range(2, pages + 1):
            entries, _, _ = scrape_page(BASE + "?group=SA%3AMP&page=" + str(page))
            samp_ids.update(item["id"] for item in entries)
            if page % 6 == 0:
                print(f"SA-MP filter: page {page}/{pages}, IDs={len(samp_ids)}", flush=True)
    except Exception as exc:
        print("WARNING: SA-MP filter scrape failed; category labels will be used:", exc, flush=True)
    return samp_ids

def download_one(item):
    url = item.get("image_url")
    if not url:
        return None
    try:
        response = requests.get(url, headers=HEADERS, timeout=30)
        if response.status_code != 200 or not response.content:
            return None
        from io import BytesIO
        image = Image.open(BytesIO(response.content)).convert("RGBA")
        image.thumbnail((TILE - 8, TILE - 8), Image.Resampling.LANCZOS)
        return image
    except Exception:
        return None

def placeholder(model_id, name):
    image = Image.new("RGBA", (TILE, TILE), (29, 36, 49, 255))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((4, 4, TILE - 5, TILE - 5), radius=8, outline=(65, 82, 107, 255), width=2)
    try:
        font_big = ImageFont.truetype("DejaVuSans-Bold.ttf", 17)
        font_small = ImageFont.truetype("DejaVuSans.ttf", 8)
    except Exception:
        font_big = ImageFont.load_default()
        font_small = ImageFont.load_default()
    draw.text((TILE / 2, 28), str(model_id), fill=(145, 190, 245, 255), anchor="mm", font=font_big)
    short = (name or "NO PREVIEW")[:14]
    draw.text((TILE / 2, 52), short, fill=(179, 190, 207, 255), anchor="mm", font=font_small)
    return image

def make_atlases(entries):
    PREVIEW_DIR.mkdir(parents=True, exist_ok=True)
    # Remove prior sprite sheets to prevent old pages from remaining in APK.
    for old in PREVIEW_DIR.glob("atlas_*.webp"):
        old.unlink()

    catalog = []
    real_previews = 0
    atlas_count = (len(entries) + PER_ATLAS - 1) // PER_ATLAS

    for atlas_index in range(atlas_count):
        page_entries = entries[atlas_index * PER_ATLAS:(atlas_index + 1) * PER_ATLAS]
        atlas = Image.new("RGB", (TILE * ATLAS_SIDE, TILE * ATLAS_SIDE), (19, 23, 32))
        for slot, item in enumerate(page_entries):
            source = item.pop("_image", None)
            has_preview = source is not None
            if source is None:
                source = placeholder(item["id"], item["name"])
            # Center every preview on a consistent dark tile.
            tile = Image.new("RGBA", (TILE, TILE), (19, 23, 32, 255))
            x = (TILE - source.width) // 2
            y = (TILE - source.height) // 2
            tile.alpha_composite(source, (x, y))
            px = (slot % ATLAS_SIDE) * TILE
            py = (slot // ATLAS_SIDE) * TILE
            atlas.paste(tile.convert("RGB"), (px, py))
            if has_preview:
                real_previews += 1
            catalog.append({
                "id": item["id"],
                "name": item["name"],
                "category": item["category"],
                "source": "SA-MP" if item.get("samp") else "GTA SA",
                "samp": bool(item.get("samp")),
                "lod": bool(item.get("lod", False)),
                "atlas": atlas_index,
                "slot": slot,
                "hasPreview": has_preview,
            })
        out = PREVIEW_DIR / f"atlas_{atlas_index:03d}.webp"
        atlas.save(out, "WEBP", quality=64, method=6)
        if atlas_index % 20 == 0 or atlas_index == atlas_count - 1:
            print(f"Packed preview atlas {atlas_index + 1}/{atlas_count}", flush=True)

    ASSET_DIR.mkdir(parents=True, exist_ok=True)
    with (ASSET_DIR / "catalog.json").open("w", encoding="utf-8") as f:
        json.dump(catalog, f, ensure_ascii=False, separators=(",", ":"))
    meta = {
        "count": len(catalog),
        "sampCount": sum(1 for x in catalog if x["samp"]),
        "gtaSaCount": sum(1 for x in catalog if not x["samp"]),
        "realPreviewCount": real_previews,
        "placeholderCount": len(catalog) - real_previews,
        "lodCount": sum(1 for x in catalog if x["lod"]),
        "source": "https://gtamidori.com/objects",
    }
    with (ASSET_DIR / "catalog_meta.json").open("w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
    return meta

def main():
    max_pages = int(os.environ.get("MAX_PAGES", "194"))
    min_count = int(os.environ.get("MIN_MODELS", "8000"))
    first_url = BASE + "?page=1"
    first_response = requests.get(first_url, headers=HEADERS, timeout=35)
    first_response.raise_for_status()
    pages = min(max_pages, get_page_count(first_response.text) or max_pages)
    print(f"Source reports {get_page_count(first_response.text)} pages; scraping {pages}.", flush=True)

    merged = {}
    def add_items(items):
        for item in items:
            current = merged.get(item["id"])
            if current is None or (current["name"].startswith("model_") and not item["name"].startswith("model_")):
                merged[item["id"]] = item

    first_items, _, _ = scrape_page(first_url)
    add_items(first_items)
    print(f"Page 1/{pages}: {len(first_items)} image records", flush=True)

    for page in range(2, pages + 1):
        try:
            entries, _, _ = scrape_page(BASE + "?page=" + str(page))
            add_items(entries)
            if page % 10 == 0 or page == pages:
                print(f"Base catalog: page {page}/{pages}, unique models={len(merged)}", flush=True)
        except Exception as exc:
            print(f"WARNING: failed page {page}: {exc}", flush=True)
            time.sleep(1)

    samp_ids = fetch_samp_ids()
    for model_id in samp_ids:
        if model_id in merged:
            merged[model_id]["samp"] = True
            if merged[model_id]["category"] in ("Lainnya", "Generic"):
                merged[model_id]["category"] = "SA-MP"

    entries = sorted(merged.values(), key=lambda x: x["id"])
    if len(entries) < min_count:
        raise RuntimeError(
            f"Only {len(entries)} models could be parsed; expected at least {min_count}. "
            "The upstream page structure may have changed; see the diagnostic samples above."
        )

    print(f"Downloading {len(entries)} image previews...", flush=True)
    completed = 0
    real_count = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=10) as pool:
        futures = {pool.submit(download_one, item): item for item in entries}
        for future in concurrent.futures.as_completed(futures):
            item = futures[future]
            try:
                image = future.result()
            except Exception:
                image = None
            item["_image"] = image
            completed += 1
            if image is not None:
                real_count += 1
            if completed % 500 == 0 or completed == len(entries):
                print(f"Images {completed}/{len(entries)} downloaded; real={real_count}", flush=True)

    meta = make_atlases(entries)
    print("CATALOG_RESULT=" + json.dumps(meta, ensure_ascii=False), flush=True)

if __name__ == "__main__":
    main()
