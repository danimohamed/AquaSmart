"""Numerical helpers shared by the runtime, the registry builder and tests."""
from __future__ import annotations

import hashlib
from pathlib import Path
from typing import Any, Iterable, Mapping

import numpy as np


def sha256_bytes(payload: bytes) -> str:
    return hashlib.sha256(payload).hexdigest()


def sha256_file(path: str | Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def sha256_arrays(arrays: Mapping[str, np.ndarray]) -> str:
    """Order-independent-of-dict-order digest of a set of named float arrays.

    Keys are sorted, then each key is hashed together with the C-contiguous
    float64 (or original dtype) bytes of the array.
    """
    digest = hashlib.sha256()
    for key in sorted(arrays):
        arr = np.ascontiguousarray(arrays[key])
        digest.update(key.encode("utf-8"))
        digest.update(b"\x00")
        digest.update(arr.dtype.str.encode("ascii"))
        digest.update(b"\x00")
        digest.update(np.asarray(arr.shape, dtype=np.int64).tobytes())
        digest.update(arr.tobytes())
    return digest.hexdigest()


def sha256_feature_matrix(matrix: np.ndarray, features: Iterable[str]) -> str:
    """Digest of a feature matrix together with its column order."""
    digest = hashlib.sha256()
    for name in features:
        digest.update(str(name).encode("utf-8"))
        digest.update(b"\x00")
    arr = np.ascontiguousarray(matrix, dtype=np.float64)
    digest.update(np.asarray(arr.shape, dtype=np.int64).tobytes())
    digest.update(arr.tobytes())
    return digest.hexdigest()


def to_builtin(value: Any) -> Any:
    """Recursively convert numpy scalars/arrays to JSON-serialisable builtins."""
    if isinstance(value, dict):
        return {str(k): to_builtin(v) for k, v in value.items()}
    if isinstance(value, (list, tuple)):
        return [to_builtin(v) for v in value]
    if isinstance(value, np.ndarray):
        return value.tolist()
    if isinstance(value, (np.floating,)):
        return float(value)
    if isinstance(value, (np.integer,)):
        return int(value)
    if isinstance(value, (np.bool_,)):
        return bool(value)
    if isinstance(value, Path):
        return str(value)
    return value
