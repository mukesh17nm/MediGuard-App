"""Read-only compatibility analysis of the existing table + RPC from a PostgREST OpenAPI document.

Works offline on a saved OpenAPI JSON (--schema-file) or online via SupabaseClient.get_openapi().
It never writes, never alters schema.
"""
from __future__ import annotations

import re
from typing import Any


def _tables(spec: dict[str, Any]) -> dict[str, Any]:
    return spec.get("definitions") or spec.get("components", {}).get("schemas", {}) or {}


def analyze_openapi(spec: dict[str, Any], mapping: dict[str, Any]) -> list[dict[str, str]]:
    f: list[dict[str, str]] = []

    def add(level, msg):
        f.append({"level": level, "message": msg})

    table = mapping["table"]
    tdef = _tables(spec).get(table)
    if not tdef:
        add("error", f"Table/view '{table}' not found in the OpenAPI document (wrong name, not exposed, or key lacks access).")
        return f
    props = tdef.get("properties", {})
    required = set(tdef.get("required", []))
    add("ok", f"Table '{table}' found with columns: {', '.join(sorted(props))}")

    for role in ("content_column", "embedding_column", "metadata_column"):
        col = mapping[role]
        if col not in props:
            add("error", f"{role} '{col}' does not exist. Edit config/supabase_mapping.json to the real column name.")
    emb = props.get(mapping["embedding_column"], {})
    fmt = str(emb.get("format", "")) + " " + str(emb.get("description", ""))
    m = re.search(r"vector\((\d+)\)", fmt)
    if m:
        d = int(m.group(1))
        add("ok" if d == mapping["expected_dimensions"] else "error",
            f"Embedding column is vector({d}); package produces {mapping['expected_dimensions']}.")
    elif emb:
        add("warn", f"Embedding column type '{emb.get('format') or emb.get('type')}' - dimension not visible via the API. "
                    "Run sql/diagnostics/check_vector_dimension.sql in the Supabase SQL editor.")
    meta = props.get(mapping["metadata_column"], {})
    if meta and "json" not in str(meta.get("format", "")).lower() and meta.get("type") not in ("object", None):
        add("warn", f"Metadata column type is '{meta.get('format') or meta.get('type')}', expected json/jsonb.")

    mapped = {mapping["content_column"], mapping["embedding_column"], mapping["metadata_column"],
              *mapping.get("extra_columns", {}), *mapping.get("extra_columns_from_chunk", {})}
    unmapped_required = sorted(c for c in required if c not in mapped and c != "id")
    if unmapped_required:
        add("error", "Required (NOT NULL, no default) columns the adapter does not fill: "
                     + ", ".join(unmapped_required) + ". Add them under extra_columns / extra_columns_from_chunk.")
    elif required:
        add("ok", "All required columns are covered by the mapping.")
    other = sorted(set(props) - mapped - {"id", "created_at"})
    if other:
        add("warn", "Existing columns left unset (NULL/default) by this adapter: " + ", ".join(other)
            + ". Check your chat function does not filter on them (e.g. a 'source' or 'category' column).")

    rpc = mapping["rpc"]
    path = spec.get("paths", {}).get(f"/rpc/{rpc['name']}")
    if not path:
        add("error", f"RPC '{rpc['name']}' not found in OpenAPI document.")
        return f
    body_props: dict[str, Any] = {}
    for p in path.get("post", {}).get("parameters", []):
        if p.get("in") == "body":
            body_props = p.get("schema", {}).get("properties", {})
    add("ok", f"RPC '{rpc['name']}' found with parameters: {', '.join(sorted(body_props)) or '(none visible)'}")
    for role in ("embedding_param", "count_param", "threshold_param"):
        name = rpc.get(role)
        if name and body_props and name not in body_props:
            add("error" if role == "embedding_param" else "warn",
                f"RPC parameter '{name}' not present. Edit rpc.{role} in the mapping to the real name.")
    qe = body_props.get(rpc["embedding_param"], {})
    m2 = re.search(r"vector\((\d+)\)", str(qe.get("format", "")))
    if m2 and int(m2.group(1)) != mapping["expected_dimensions"]:
        add("error", f"RPC expects vector({m2.group(1)}), package produces {mapping['expected_dimensions']}.")
    add("warn", "OpenAPI cannot show whether the RPC filters on other columns or metadata. "
                "Run sql/diagnostics/inspect_rpc_definition.sql and read the function body before ingesting.")
    return f


def summarize(findings: list[dict[str, str]]) -> str:
    icon = {"ok": "[ OK ]", "warn": "[WARN]", "error": "[FAIL]"}
    lines = [f"{icon[x['level']]} {x['message']}" for x in findings]
    errs = sum(x["level"] == "error" for x in findings)
    lines.append("")
    lines.append("RESULT: " + ("COMPATIBLE (review warnings)" if not errs else f"{errs} blocking issue(s) - do NOT ingest yet"))
    return "\n".join(lines)
