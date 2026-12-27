#!/usr/bin/env python3
"""
Generate SQL update queries for sticker_packs.tray_image_url using
google_drive_links_with_thumbs.csv
"""

import csv
import os
import sys

CSV_PATH = "/Users/prashant/telegram-sticker-extractor/output/google_drive_links_with_thumbs.csv"
OUTPUT_SQL = "update_thumbnails.sql"

def main():
    if not os.path.exists(CSV_PATH):
        print(f"Error: CSV file not found at {CSV_PATH}", file=sys.stderr)
        sys.exit(1)

    updates = []
    with open(CSV_PATH, mode="r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            zip_name = row.get("zip_name", "").strip()
            if not zip_name:
                continue
            pack_id = zip_name[:-4] if zip_name.lower().endswith(".zip") else zip_name
            
            thumb_url = row.get("thumb_download_url", "").strip()
            thumb_file_id = row.get("thumb_drive_file_id", "").strip()
            
            if not thumb_url and thumb_file_id:
                thumb_url = f"https://drive.google.com/uc?export=download&id={thumb_file_id}"
                
            if thumb_url:
                updates.append((pack_id, thumb_url))

    print(f"Parsed {len(updates)} thumbnail links from CSV.")

    with open(OUTPUT_SQL, mode="w", encoding="utf-8") as out:
        out.write("-- SQL Update Queries for Sticker Pack Tray Thumbnails\n")
        out.write("BEGIN;\n\n")
        for pack_id, thumb_url in updates:
            safe_id = pack_id.replace("'", "''")
            safe_url = thumb_url.replace("'", "''")
            out.write(
                f"UPDATE sticker_packs SET tray_image_url = '{safe_url}' WHERE id = '{safe_id}';\n"
            )
        out.write("\nCOMMIT;\n")

    print(f"Generated SQL file: {OUTPUT_SQL} with {len(updates)} update statements.")

if __name__ == "__main__":
    main()
