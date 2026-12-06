"""Pure-numpy inference: faithful forward passes of the trained LSTM/TCN nets.

Why numpy instead of torch in the container?
    * the CPU torch wheel is ~200 MB; the deployable models (< 1.5 MB) do not
      justify it,
    * the forward pass is ~1 kFLOP-scale work per window; numpy is fast enough
      (< 200 ms requirement, measured ~1-5 ms),
    * the numerics were verified window-by-window against torch
      (``scripts/verify_equivalence.py``) on random and boundary windows.

Design notes
    * Parameters are stored losslessly as ``.npz`` (one array per state_dict
      key, original dtype, ``allow_pickle=False``) and re-assembled here.
    * The TCN weight-norm parametrisation
      (``parametrizations.weight.original0/1`` = ``g``/``v``) is folded at load
      time exactly as torch does in ``weight_norm``:
      ``w = g * v / ||v||_2`` over dims ``(1, 2)`` (``dim=0`` is the output
      channel axis).
    * Everything runs in float64 (about 1e-7 relative error vs float32 torch,
      far below the 1e-4 contract) so results are reproducible across BLAS
      backends.
"""
from __future__ import annotations

import threading
from pathlib import Path
from typing import Any, Dict, List, Mapping, Optional, Sequence

import numpy as np

from .errors import ArtifactCorrupted

NPZ_FORMAT_VERSION = 1


# ---------------------------------------------------------------------------
# Activations
# ---------------------------------------------------------------------------
def _sigmoid(x: np.ndarray) -> np.ndarray:
    # Numerically stable logistic (avoids overflow for |x| > ~700).
    out = np.empty_like(x)
    pos = x >= 0
    out[pos] = 1.0 / (1.0 + np.exp(-x[pos]))
    ex = np.exp(x[~pos])
    out[~pos] = ex / (1.0 + ex)
    return out


# ---------------------------------------------------------------------------
# LSTM
# ---------------------------------------------------------------------------
def lstm_forward(params: Mapping[str, np.ndarray], x: np.ndarray, hidden_size: int) -> np.ndarray:
    """``src.models.lstm.LSTMNet.forward`` in eval mode (dropout disabled).

    ``x``: ``(batch, seq_len, n_features)`` -> ``(batch, horizon)``.
    PyTorch gate order inside the 4H bias/weight block: input, forget, cell, output.
    """
    batch, seq_len, _ = x.shape
    n_layers = 1 + max(int(k.split("_l")[-1]) for k in params if k.startswith("lstm.weight_ih_l"))
    h = x.astype(np.float64, copy=False)
    H = hidden_size
    for layer in range(n_layers):
        w_ih = params[f"lstm.weight_ih_l{layer}"]
        w_hh = params[f"lstm.weight_hh_l{layer}"]
        b_ih = params[f"lstm.bias_ih_l{layer}"]
        b_hh = params[f"lstm.bias_hh_l{layer}"]
        # Input projections for the whole window at once; recurrent part per step.
        gates = h @ w_ih.T + b_ih  # (batch, seq_len, 4H)
        cell = np.zeros((batch, H), dtype=np.float64)
        hidden = np.zeros((batch, H), dtype=np.float64)
        outs = np.empty((batch, seq_len, H), dtype=np.float64)
        for t in range(seq_len):
            g = gates[:, t, :] + hidden @ w_hh.T + b_hh
            i = _sigmoid(g[:, :H])
            f = _sigmoid(g[:, H:2 * H])
            gg = np.tanh(g[:, 2 * H:3 * H])
            o = _sigmoid(g[:, 3 * H:])
            cell = f * cell + i * gg
            hidden = o * np.tanh(cell)
            outs[:, t, :] = hidden
        h = outs
    last = h[:, -1, :]
    return last @ params["head.weight"].T + params["head.bias"]


# ---------------------------------------------------------------------------
# TCN
# ---------------------------------------------------------------------------
def causal_conv1d(x: np.ndarray, weight: np.ndarray, bias: np.ndarray, dilation: int) -> np.ndarray:
    """Causal 1-D convolution (left padding + chomp), batch-first channels.

    ``x``: ``(batch, in_channels, time)``, ``weight``: ``(out, in, kernel)``.
    PyTorch ``Conv1d(padding=(k-1)*d)`` pads both sides then ``Chomp1d`` removes
    the ``(k-1)*d`` right-most outputs; left-only padding with ``k`` kept gives
    exactly the same tensor (padding is zero either way).
    """
    batch, in_ch, time = x.shape
    out_ch, _, kernel = weight.shape
    span = dilation * (kernel - 1) + 1
    padded = np.pad(x, ((0, 0), (0, 0), (dilation * (kernel - 1), 0)))
    windows = np.lib.stride_tricks.sliding_window_view(padded, span, axis=2)[:, :, :, ::dilation]
    # (batch, in, time, kernel) @ (in, kernel, out) -> (batch, time, out)
    out = np.tensordot(windows, weight.transpose(1, 2, 0), axes=([1, 3], [0, 1]))
    out = np.ascontiguousarray(out).transpose(0, 2, 1)
    out += bias[None, :, None]
    if out.shape[2] != time:  # defensive: never silently slice
        raise RuntimeError(f"causal_conv1d produced {out.shape[2]} steps, expected {time}")
    return out


def fold_weight_norm(g: np.ndarray, v: np.ndarray) -> np.ndarray:
    """``torch.nn.utils.parametrizations.weight_norm`` (dim=0): ``g * v / ||v||``."""
    norm = np.sqrt(np.sum(v.astype(np.float64) ** 2, axis=(1, 2), keepdims=True))
    return (g.astype(np.float64) * v.astype(np.float64)) / norm


def fold_tcn_weights(params: Mapping[str, np.ndarray]) -> Dict[str, np.ndarray]:
    """Convert a TCN state_dict (with parametrisations) to plain conv weights."""
    folded: Dict[str, np.ndarray] = {}
    for key, value in params.items():
        prefix, _, rest = key.rpartition(".parametrizations.weight.original")
        if prefix and rest in ("0", "1"):
            continue
        folded[key] = value
    conv_prefixes = sorted({k.split(".parametrizations.weight.original")[0]
                            for k in params if ".parametrizations.weight.original" in k})
    for prefix in conv_prefixes:
        folded[f"{prefix}.weight"] = fold_weight_norm(
            params[f"{prefix}.parametrizations.weight.original0"],
            params[f"{prefix}.parametrizations.weight.original1"],
        )
    return folded


def tcn_forward(params: Mapping[str, np.ndarray], x: np.ndarray, dilations: Sequence[int]) -> np.ndarray:
    """``src.models.tcn.TCNNet.forward`` in eval mode (dropout disabled).

    ``params`` must contain plain (already folded) float64 conv weights; use
    :func:`prepare_inference_params` once per model instead of folding per call.
    """
    folded = params
    h = np.ascontiguousarray(x.transpose(0, 2, 1)).astype(np.float64)
    for block, dilation in enumerate(dilations):
        prefix = f"network.{block}"
        residual = h
        h = causal_conv1d(h, folded[f"{prefix}.conv1.weight"], folded[f"{prefix}.conv1.bias"], dilation)
        h = np.maximum(h, 0.0)
        h = causal_conv1d(h, folded[f"{prefix}.conv2.weight"], folded[f"{prefix}.conv2.bias"], dilation)
        h = np.maximum(h, 0.0)
        if f"{prefix}.downsample.weight" in folded:
            residual = causal_conv1d(residual, folded[f"{prefix}.downsample.weight"],
                                     folded[f"{prefix}.downsample.bias"], 1)
        h = np.maximum(h + residual, 0.0)
    last = h[:, :, -1]
    return last @ params["head.weight"].T + params["head.bias"]


# ---------------------------------------------------------------------------
# Artifact I/O
# ---------------------------------------------------------------------------
def load_npz_params(path: str | Path) -> Dict[str, np.ndarray]:
    """Load a lossless ``.npz`` state_dict (no pickle)."""
    path = Path(path)
    if not path.exists():
        raise ArtifactCorrupted(f"Model artifact not found: {path}")
    try:
        with np.load(path, allow_pickle=False) as data:
            format_version = int(data["__format_version__"][0]) if "__format_version__" in data.files else 0
            if format_version != NPZ_FORMAT_VERSION:
                raise ArtifactCorrupted(
                    f"{path} was written with format version {format_version}, "
                    f"this runtime expects {NPZ_FORMAT_VERSION}."
                )
            return {k: data[k] for k in data.files if not k.startswith("__")}
    except ArtifactCorrupted:
        raise
    except Exception as exc:  # noqa: BLE001 - surface a stable error code
        raise ArtifactCorrupted(f"Cannot read model artifact {path}: {exc}") from exc


def save_npz_params(path: str | Path, params: Mapping[str, np.ndarray], extra_meta: Optional[Dict[str, Any]] = None) -> None:
    """Write a lossless ``.npz`` (original dtypes, no pickle)."""
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    payload: Dict[str, np.ndarray] = {k: np.asarray(v) for k, v in params.items()}
    payload["__format_version__"] = np.asarray([NPZ_FORMAT_VERSION], dtype=np.int64)
    if extra_meta:
        import json

        payload["__meta__"] = np.asarray(json.dumps(extra_meta, sort_keys=True))
    tmp = path.with_name(path.name + ".tmp")
    try:
        with open(tmp, "wb") as handle:  # file object: numpy writes exactly this name
            np.savez(handle, **payload)
        tmp.replace(path)
    finally:
        tmp.unlink(missing_ok=True)


def prepare_inference_params(entry: Mapping[str, Any], params: Mapping[str, np.ndarray]) -> Dict[str, np.ndarray]:
    """Pre-compute everything that does not depend on the input window.

    * TCN: fold the weight-norm parametrisation once (it is input independent);
    * all models: cast weights to float64 once (avoids per-request copies).
    """
    source = fold_tcn_weights(params) if entry["name"].lower() != "lstm" else dict(params)
    return {k: np.asarray(v, dtype=np.float64) for k, v in source.items()}


def read_npz_meta(path: str | Path) -> Dict[str, Any]:
    import json

    with np.load(path, allow_pickle=False) as data:
        if "__meta__" not in data.files:
            return {}
        return json.loads(str(data["__meta__"][()]))


# ---------------------------------------------------------------------------
# Runtime
# ---------------------------------------------------------------------------
class ModelRuntime:
    """Loads npz artifacts on demand and runs the matching forward pass."""

    def __init__(self, model_dir: str | Path) -> None:
        self.model_dir = Path(model_dir)
        self._cache: Dict[str, Dict[str, np.ndarray]] = {}
        self._lock = threading.Lock()

    def load(self, entry: Mapping[str, Any]) -> Dict[str, np.ndarray]:
        """Load (once) and prepare the inference parameters of ``entry``."""
        model_id = str(entry["id"])
        with self._lock:
            if model_id not in self._cache:
                path = self.model_dir / f"{model_id}.npz"
                self._cache[model_id] = prepare_inference_params(entry, load_npz_params(path))
            return self._cache[model_id]

    def is_loaded(self, model_id: str) -> bool:
        return model_id in self._cache

    @property
    def loaded_ids(self) -> List[str]:
        return sorted(self._cache)

    def predict(self, entry: Mapping[str, Any], scaled_window: np.ndarray) -> np.ndarray:
        """Run ``scaled_window`` ``(1, seq_len, n_features)`` -> ``(horizon,)``."""
        params = self.load(entry)
        hidden = params["head.weight"].shape[1]
        declared = (entry["params"].get("hidden_size") if entry["name"].lower() == "lstm"
                    else entry["params"].get("num_channels"))
        if isinstance(declared, list):
            declared = declared[-1] if declared else hidden
        if declared is not None and hidden != int(declared):
            raise ArtifactCorrupted(
                f"{entry['id']}: artifact head has {hidden} units, registry declares {entry['params']}"
            )
        if entry["name"].lower() == "lstm":
            raw = lstm_forward(params, scaled_window, int(entry["params"]["hidden_size"]))
        else:
            raw = tcn_forward(params, scaled_window, entry["params"]["dilations"])
        raw = np.asarray(raw, dtype=np.float64).reshape(-1)
        if raw.shape[0] != int(entry.get("forecast_horizon", 1)):
            raise ArtifactCorrupted(
                f"{entry['id']}: network returned {raw.shape[0]} values, registry says {entry.get('forecast_horizon')}"
            )
        return raw

    def clear(self) -> None:
        with self._lock:
            self._cache.clear()
