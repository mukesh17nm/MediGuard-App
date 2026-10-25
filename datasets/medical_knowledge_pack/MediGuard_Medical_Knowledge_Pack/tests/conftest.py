import copy
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT))

from mgkp.chunking import chunk_records  # noqa: E402
from mgkp.schema import load_jsonl  # noqa: E402


@pytest.fixture(scope="session")
def root():
    return ROOT


@pytest.fixture(scope="session")
def records():
    return load_jsonl(ROOT / "data" / "starter" / "records.jsonl")


@pytest.fixture()
def rec(records):
    return copy.deepcopy(records[0])


@pytest.fixture(scope="session")
def chunks(records):
    return chunk_records(records)
