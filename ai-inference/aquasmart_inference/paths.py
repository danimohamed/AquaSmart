"""Import bootstrap for the AquaSmart research code (``src/``).

The research package lives at the repository root and is imported as
``src.*``. The service is installed/copied into a container *without* ``src``
(it embeds numpy models + config snapshots only), so this module makes the
research root optional: ``ensure_research_path()`` adds it to ``sys.path`` when
present, ``import_research_module()`` raises an actionable error otherwise.
"""
from __future__ import annotations

import importlib
import sys
from pathlib import Path
from types import ModuleType

from . import config

_SERVICE_DIR = Path(__file__).resolve().parent.parent

_ensured = False


def ensure_research_path(project_root: Path | None = None) -> Path | None:
    """Add the research root to ``sys.path`` if ``<root>/src`` exists.

    Returns the root that was added (or ``None`` when ``src`` is unavailable).
    """
    global _ensured
    root = Path(project_root) if project_root is not None else config.settings().project_root
    src = root / "src"
    if not src.is_dir():
        return None
    if not _ensured:
        root_str = str(root)
        if root_str not in sys.path:
            sys.path.insert(0, root_str)
        _ensured = True
    return root


def research_available(project_root: Path | None = None) -> bool:
    return ensure_research_path(project_root) is not None


def import_research_module(dotted: str) -> ModuleType:
    """Import ``src.xxx`` from the research root, or fail with a clear message."""
    root = ensure_research_path()
    if root is None:
        raise RuntimeError(
            "The AquaSmart research code (src/) is not available next to the service. "
            "Set AQUASMART_PROJECT_ROOT to the repository root (containing src/) to use "
            "tools that rebuild artifacts or verify numerical equivalence."
        )
    return importlib.import_module(dotted)
