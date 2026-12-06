# AquaSmart ai-inference — CPU, non-root, pure-numpy runtime.
#
# torch is installed *only* to satisfy the build tooling that is optionally
# copied in the image (registry rebuild); the serving process never imports it
# (`torch_used: false` in /health).
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1 \
    AQUASMART_ALLOW_ONLINE_DATA=true \
    AQUASMART_TORCH_THREADS=2

WORKDIR /app

COPY requirements-docker.txt /app/requirements-docker.txt
RUN pip install --no-cache-dir -r /app/requirements-docker.txt \
 && pip install --no-cache-dir --index-url https://download.pytorch.org/whl/cpu torch==2.9.0+cpu

# Service code, registry, numpy model artifacts and the native-resolution
# reference series (~3.5 MB total) ship inside the image.
COPY aquasmart_inference /app/aquasmart_inference
COPY scripts /app/scripts
COPY artifacts /app/artifacts
COPY reference /app/reference
COPY data /app/data

RUN useradd --create-home --uid 10001 aquasmart \
 && mkdir -p /app/cache \
 && chown -R aquasmart:aquasmart /app
USER aquasmart

ENV AQUASMART_ARTIFACT_DIR=/app/artifacts \
    AQUASMART_REFERENCE_DIR=/app/reference \
    AQUASMART_LIVE_CACHE_DIR=/app/cache

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD python -c "import urllib.request,sys;sys.exit(0 if urllib.request.urlopen('http://localhost:8000/health',timeout=3).status==200 else 1)"

CMD ["uvicorn", "aquasmart_inference.main:app", "--host", "0.0.0.0", "--port", "8000"]
