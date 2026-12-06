"""CLI: ``python -m aquasmart_inference.build_reference``."""

from __future__ import annotations

import sys

from .reference_data import main

if __name__ == "__main__":
    sys.exit(main())
