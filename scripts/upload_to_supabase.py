#!/usr/bin/env python3
"""
Upload sticker pack metadata from google_drive_links.csv to Supabase / PostgreSQL.

Supports:
1. Supabase REST API (via HTTP upsert - requires NO extra packages)
2. Direct PostgreSQL connection (if psycopg2 is installed)
3. SQL script generation (creates sticker_packs.sql for running in Supabase SQL Editor)

Usage:
  # 1. Generate SQL file only (no credentials needed):
  python3 scripts/upload_to_supabase.py --sql-only

  # 2. Upload via Supabase REST API:
  python3 scripts/upload_to_supabase.py --supabase-url "https://xyz.supabase.co" --supabase-key "your_service_role_or_anon_key"

  # 3. Upload via direct PostgreSQL connection string:
  python3 scripts/upload_to_supabase.py --db-url "postgresql://postgres:password@db.xyz.supabase.co:5432/postgres"
"""

import argparse
import csv
import json
import os
import re
import sys
import urllib.request
import urllib.error
import zipfile
from pathlib import Path


DEFAULT_CSV_PATH = "/Users/prashant/telegram-sticker-extractor/output/google_drive_links.csv"
TABLE_NAME = "sticker_packs"


def parse_pack_row(row: dict) -> dict:
    zip_name = row.get("zip_name", "")
    stem = zip_name[:-4] if zip_name.lower().endswith(".zip") else zip_name
    animated = "-animated-" in zip_name.lower()

    # Determine sticker count from local zip if available
    total_stickers = 0
    local_path = row.get("local_path", "")
    if local_path and os.path.isfile(local_path):
        try:
            with zipfile.ZipFile(local_path, "r") as z:
                total_stickers = len([
                    n for n in z.namelist()
                    if not n.endswith("/") and (n.lower().endswith(".webp") or n.lower().endswith(".png"))
                ])
        except Exception:
            pass

    # Clean display name
    clean_name = re.sub(r"-(static|animated)-\d+", "", stem, flags=re.IGNORECASE)
    clean_name = re.sub(r"_by_.*", "", clean_name, flags=re.IGNORECASE)
    clean_name = clean_name.replace("_", " ").strip()

    # Extract volume / part number
    part_match = re.search(r"-(?:static|animated)-(\d+)", stem, flags=re.IGNORECASE)
    part_num = f" Vol {int(part_match.group(1))}" if part_match else ""
    display_name = (clean_name + part_num).title()

    # Extract publisher if formatted as _by_<author>
    pub_match = re.search(r"_by_([a-zA-Z0-9_]+)", stem, flags=re.IGNORECASE)
    publisher = pub_match.group(1).replace("_", " ") if pub_match else "Anime Stickers"

    # Extract search tags
    words = re.findall(r"[a-zA-Z]{3,}", clean_name.lower())
    tags = list(dict.fromkeys(words + (["animated"] if animated else ["static"])))

    # Direct download URL
    file_id = row.get("drive_file_id", "").strip()
    zip_url = row.get("direct_download_url", "").strip()
    if not zip_url and file_id:
        zip_url = f"https://drive.google.com/uc?export=download&id={file_id}"

    return {
        "id": stem,
        "name": display_name,
        "publisher": publisher,
        "tags": tags,
        "animated": animated,
        "zip_url": zip_url,
        "total_stickers": total_stickers,
    }


def generate_sql_file(packs: list[dict], output_path: str):
    """Generates an idempotent SQL script to create the table and upsert all packs."""
    with open(output_path, "w", encoding="utf-8") as f:
        f.write(f"""-- Supabase / PostgreSQL Sticker Packs Setup & Seed
-- Table definition
CREATE TABLE IF NOT EXISTS {TABLE_NAME} (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    publisher TEXT NOT NULL,
    tags TEXT[] DEFAULT '{{}}',
    animated BOOLEAN NOT NULL DEFAULT FALSE,
    zip_url TEXT NOT NULL,
    total_stickers INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ DEFAULT NOW()
);

-- Full-text search index
CREATE INDEX IF NOT EXISTS idx_{TABLE_NAME}_search ON {TABLE_NAME} USING GIN (
    to_tsvector('english', name || ' ' || publisher || ' ' || array_to_string(tags, ' '))
);

-- Enable Row Level Security (RLS) for public read
ALTER TABLE {TABLE_NAME} ENABLE ROW LEVEL SECURITY;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_policies WHERE tablename = '{TABLE_NAME}' AND policyname = 'Allow public read-only'
    ) THEN
        CREATE POLICY "Allow public read-only" ON {TABLE_NAME} FOR SELECT USING (true);
    END IF;
END $$;

-- Insert or update rows
""")
        for p in packs:
            # Escape strings for SQL
            p_id = p["id"].replace("'", "''")
            p_name = p["name"].replace("'", "''")
            p_pub = p["publisher"].replace("'", "''")
            p_url = p["zip_url"].replace("'", "''")
            p_anim = "TRUE" if p["animated"] else "FALSE"
            p_stickers = p["total_stickers"]

            # Format postgres TEXT[] array: '{"tag1", "tag2"}'
            escaped_tags = [t.replace('"', '\\"').replace("'", "''") for t in p["tags"]]
            tags_literal = "'{" + ", ".join(f'"{t}"' for t in escaped_tags) + "}'"

            sql = (
                f"INSERT INTO {TABLE_NAME} (id, name, publisher, tags, animated, zip_url, total_stickers) "
                f"VALUES ('{p_id}', '{p_name}', '{p_pub}', {tags_literal}, {p_anim}, '{p_url}', {p_stickers}) "
                f"ON CONFLICT (id) DO UPDATE SET "
                f"name = EXCLUDED.name, "
                f"publisher = EXCLUDED.publisher, "
                f"tags = EXCLUDED.tags, "
                f"animated = EXCLUDED.animated, "
                f"zip_url = EXCLUDED.zip_url, "
                f"total_stickers = EXCLUDED.total_stickers;\n"
            )
            f.write(sql)

    print(f"SQL file generated successfully: {output_path} ({len(packs)} packs)")


def upload_via_supabase_api(packs: list[dict], supabase_url: str, supabase_key: str, batch_size: int = 50):
    """Uploads packs in batches using Supabase's PostgREST endpoint with upsert."""
    base_url = supabase_url.rstrip("/")
    endpoint = f"{base_url}/rest/v1/{TABLE_NAME}"

    headers = {
        "apikey": supabase_key,
        "Authorization": f"Bearer {supabase_key}",
        "Content-Type": "application/json",
        "Prefer": "resolution=merge-duplicates",
    }

    total = len(packs)
    uploaded = 0

    print(f"Uploading {total} packs to Supabase ({base_url}) in batches of {batch_size}...")

    for i in range(0, total, batch_size):
        batch = packs[i : i + batch_size]
        payload = json.dumps(batch).encode("utf-8")

        req = urllib.request.Request(endpoint, data=payload, headers=headers, method="POST")
        try:
            with urllib.request.urlopen(req) as resp:
                if resp.status in (200, 201):
                    uploaded += len(batch)
                    print(f"[{uploaded}/{total}] Upserted batch {i // batch_size + 1}")
                else:
                    print(f"Warning: batch {i // batch_size + 1} returned HTTP {resp.status}")
        except urllib.error.HTTPError as e:
            error_body = e.read().decode("utf-8", errors="ignore")
            print(f"HTTP Error {e.code} uploading batch {i // batch_size + 1}: {error_body}", file=sys.stderr)
            sys.exit(1)
        except Exception as e:
            print(f"Error uploading batch {i // batch_size + 1}: {e}", file=sys.stderr)
            sys.exit(1)

    print(f"\nAll {uploaded} packs successfully uploaded to Supabase!")


def upload_via_psycopg2(packs: list[dict], db_url: str):
    """Uploads packs directly using psycopg2."""
    try:
        import psycopg2
        from psycopg2.extras import execute_values
    except ImportError:
        print("psycopg2 is not installed. Run 'pip install psycopg2-binary' or use --supabase-url/--supabase-key.", file=sys.stderr)
        sys.exit(1)

    print(f"Connecting directly to PostgreSQL...")
    conn = psycopg2.connect(db_url)
    cur = conn.cursor()

    create_table_sql = f"""
    CREATE TABLE IF NOT EXISTS {TABLE_NAME} (
        id TEXT PRIMARY KEY,
        name TEXT NOT NULL,
        publisher TEXT NOT NULL,
        tags TEXT[] DEFAULT '{{}}',
        animated BOOLEAN NOT NULL DEFAULT FALSE,
        zip_url TEXT NOT NULL,
        total_stickers INT NOT NULL DEFAULT 0,
        created_at TIMESTAMPTZ DEFAULT NOW()
    );
    CREATE INDEX IF NOT EXISTS idx_{TABLE_NAME}_search ON {TABLE_NAME} USING GIN (
        to_tsvector('english', name || ' ' || publisher || ' ' || array_to_string(tags, ' '))
    );
    ALTER TABLE {TABLE_NAME} ENABLE ROW LEVEL SECURITY;
    DO $$
    BEGIN
        IF NOT EXISTS (
            SELECT 1 FROM pg_policies WHERE tablename = '{TABLE_NAME}' AND policyname = 'Allow public read-only'
        ) THEN
            CREATE POLICY "Allow public read-only" ON {TABLE_NAME} FOR SELECT USING (true);
        END IF;
    END $$;
    """
    cur.execute(create_table_sql)

    records = [
        (
            p["id"],
            p["name"],
            p["publisher"],
            p["tags"],
            p["animated"],
            p["zip_url"],
            p["total_stickers"],
        )
        for p in packs
    ]

    upsert_sql = f"""
    INSERT INTO {TABLE_NAME} (id, name, publisher, tags, animated, zip_url, total_stickers)
    VALUES %s
    ON CONFLICT (id) DO UPDATE SET
        name = EXCLUDED.name,
        publisher = EXCLUDED.publisher,
        tags = EXCLUDED.tags,
        animated = EXCLUDED.animated,
        zip_url = EXCLUDED.zip_url,
        total_stickers = EXCLUDED.total_stickers;
    """

    print(f"Upserting {len(records)} records...")
    execute_values(cur, upsert_sql, records)
    conn.commit()
    cur.close()
    conn.close()
    print(f"Successfully uploaded {len(records)} packs to PostgreSQL!")


def main():
    parser = argparse.ArgumentParser(description="Upload sticker pack CSV data to Supabase / PostgreSQL.")
    parser.add_argument("--csv", default=DEFAULT_CSV_PATH, help="Path to google_drive_links.csv")
    parser.add_argument("--supabase-url", default=os.getenv("SUPABASE_URL"), help="Supabase project URL (https://xyz.supabase.co)")
    parser.add_argument("--supabase-key", default=os.getenv("SUPABASE_KEY") or os.getenv("SUPABASE_ANON_KEY") or os.getenv("SUPABASE_SERVICE_ROLE_KEY"), help="Supabase service role or anon key")
    parser.add_argument("--db-url", default=os.getenv("DATABASE_URL"), help="PostgreSQL connection URI")
    parser.add_argument("--sql-output", default="sticker_packs.sql", help="Path to write the generated SQL file")
    parser.add_argument("--sql-only", action="store_true", help="Only generate SQL file, do not connect to remote DB")

    args = parser.parse_args()

    if not os.path.exists(args.csv):
        print(f"Error: CSV file not found at: {args.csv}", file=sys.stderr)
        sys.exit(1)

    print(f"Reading CSV from: {args.csv}")
    packs = []
    with open(args.csv, "r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            if row.get("zip_name"):
                packs.append(parse_pack_row(row))

    print(f"Parsed {len(packs)} sticker packs.")

    # Always generate the SQL file so the user has it ready
    sql_path = Path(args.sql_output).resolve()
    generate_sql_file(packs, str(sql_path))

    if args.sql_only:
        print(f"\nDone! You can paste the contents of '{sql_path}' into Supabase SQL Editor.")
        return

    if args.supabase_url and args.supabase_key:
        upload_via_supabase_api(packs, args.supabase_url, args.supabase_key)
    elif args.db_url:
        upload_via_psycopg2(packs, args.db_url)
    else:
        print("\nNote: No --supabase-url/--supabase-key or --db-url provided.")
        print(f"You can upload the data in one step by copying '{sql_path}' into your Supabase Dashboard -> SQL Editor,")
        print("or run:")
        print(f'  python3 scripts/upload_to_supabase.py --supabase-url "YOUR_SUPABASE_URL" --supabase-key "YOUR_KEY"')


if __name__ == "__main__":
    main()
