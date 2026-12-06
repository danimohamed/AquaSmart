"""AquaSmart ``ai-inference`` microservice package.

Pure-numpy inference of the LSTM/TCN forecasters trained by the research
pipeline in ``src/``. The service never re-implements training: it reuses the
research preprocessing (``src/data``), the original model classes
(``src/models``) for verification, and the recorded scaler statistics.
"""

from __future__ import annotations

__version__ = "1.0.0"

SERVICE_NAME = "aquasmart-ai-inference"
