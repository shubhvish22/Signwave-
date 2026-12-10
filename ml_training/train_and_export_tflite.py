#!/usr/bin/env python3
"""
Reproducible trainer & pure-Python TFLite v3 FlatBuffer exporter for SignWave's
on-device 126-float hand-landmark ASL classifier (`sign_classifier.tflite`).

Generates:
  app/src/main/assets/sign_classifier.tflite
Architecture:
  Input [1, 126] (FLOAT32)
    -> FullyConnected(126 -> 48, activation=RELU)
    -> FullyConnected(48 -> 41, activation=NONE)
    -> Softmax(41) -> Output [1, 41] (FLOAT32)
Where indices 0..39 match `signs_dictionary.json` order and index 40 is `_background`.
"""

from __future__ import annotations

import hashlib
import json
import math
import pathlib
import random
import struct
from typing import Dict, List, Sequence, Tuple

ROOT = pathlib.Path(__file__).resolve().parent.parent
DICT_PATH = ROOT / "app" / "src" / "main" / "assets" / "signs_dictionary.json"
MODEL_OUT_PATH = ROOT / "app" / "src" / "main" / "assets" / "sign_classifier.tflite"

HIDDEN_DIM = 48
INPUT_DIM = 126
BACKGROUND_LABEL = "_background"


def _dist3(a: Tuple[float, float, float], b: Tuple[float, float, float]) -> float:
    return math.sqrt((a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2 + (a[2] - b[2]) ** 2)


def _normalize_hand(pts: List[Tuple[float, float, float]]) -> List[Tuple[float, float, float]]:
    wx, wy, wz = pts[0]
    mx, my, mz = pts[9]
    mid_d = math.sqrt((mx - wx) ** 2 + (my - wy) ** 2 + (mz - wz) ** 2)
    palm_idx = (0, 1, 5, 9, 13, 17)
    xs = [pts[i][0] for i in palm_idx]
    ys = [pts[i][1] for i in palm_idx]
    palm_diag = math.hypot(max(xs) - min(xs), max(ys) - min(ys))
    scale = max(mid_d, palm_diag * 0.72, 1e-3)
    inv = 1.0 / scale
    return [((x - wx) * inv, (y - wy) * inv, (z - wz) * inv) for x, y, z in pts]


def _make_hand(
    thumb: str = "tucked",  # extended, tucked, up, down, pinch, opposed
    index: str = "curled",  # extended, curled, half, pinch, spread_wide
    middle: str = "curled", # extended, curled, half, pinch, spread_wide
    ring: str = "curled",   # extended, curled, half
    pinky: str = "curled",  # extended, curled, half
    rotate_deg: float = 0.0,
    spread_factor: float = 1.0,
    rng: random.Random | None = None,
    jitter: float = 0.028,
) -> List[Tuple[float, float, float]]:
    pts: List[Tuple[float, float, float]] = [(0.0, 0.0, 0.0)] * 21

    # Palm base anchors
    pts[0] = (0.0, 0.0, 0.0)
    pts[1] = (0.19, -0.11, -0.02)
    pts[2] = (0.29, -0.25, -0.04)
    pts[5] = (0.17 * spread_factor, -0.58, 0.0)
    pts[9] = (0.02, -0.62, 0.0)
    pts[13] = (-0.14 * spread_factor, -0.58, 0.0)
    pts[17] = (-0.28 * spread_factor, -0.50, 0.0)

    def place_finger(mcp_i: int, pip_i: int, dip_i: int, tip_i: int, x_offset: float, state: str, length: float):
        mx, my, mz = pts[mcp_i]
        if state == "extended":
            pts[pip_i] = (mx + x_offset * 0.35, my - length * 0.38, mz)
            pts[dip_i] = (mx + x_offset * 0.70, my - length * 0.70, mz)
            pts[tip_i] = (mx + x_offset * 1.00, my - length * 1.00, mz)
        elif state == "spread_wide":
            pts[pip_i] = (mx + x_offset * 0.75, my - length * 0.38, mz)
            pts[dip_i] = (mx + x_offset * 1.35, my - length * 0.68, mz)
            pts[tip_i] = (mx + x_offset * 1.90, my - length * 0.96, mz)
        elif state == "half":  # curved C-like
            pts[pip_i] = (mx + x_offset * 0.3, my - length * 0.30, mz - 0.14)
            pts[dip_i] = (mx + x_offset * 0.4, my - length * 0.24, mz - 0.32)
            pts[tip_i] = (mx + x_offset * 0.3, my - length * 0.08, mz - 0.44)
        elif state == "pinch":
            pts[pip_i] = (mx + 0.02, my - length * 0.22, mz - 0.16)
            pts[dip_i] = (mx + 0.05, my - length * 0.06, mz - 0.32)
            pts[tip_i] = (0.14, -0.40, -0.34)
        else:  # curled into palm
            pts[pip_i] = (mx, my - 0.10, mz - 0.08)
            pts[dip_i] = (mx, my + 0.04, mz - 0.14)
            pts[tip_i] = (mx, my + 0.14, mz - 0.10)

    place_finger(5, 6, 7, 8, 0.06 * spread_factor, index, 0.72)
    place_finger(9, 10, 11, 12, 0.0, middle, 0.78)
    place_finger(13, 14, 15, 16, -0.06 * spread_factor, ring, 0.72)
    place_finger(17, 18, 19, 20, -0.10 * spread_factor, pinky, 0.58)

    # Thumb placement
    if thumb == "extended":
        pts[3] = (0.40, -0.39, -0.05)
        pts[4] = (0.52, -0.52, -0.06)
    elif thumb == "up":
        pts[2] = (0.20, -0.24, -0.02)
        pts[3] = (0.24, -0.52, -0.02)
        pts[4] = (0.25, -0.82, -0.02)
    elif thumb == "down":
        pts[2] = (0.20, 0.12, -0.02)
        pts[3] = (0.26, 0.34, -0.02)
        pts[4] = (0.30, 0.62, -0.02)
    elif thumb == "pinch":
        pts[3] = (0.24, -0.34, -0.18)
        pts[4] = (0.15, -0.41, -0.34)
    elif thumb == "opposed":
        pts[3] = (0.32, -0.30, -0.18)
        pts[4] = (0.28, -0.38, -0.30)
    else:  # tucked across palm
        pts[3] = (0.18, -0.32, -0.10)
        pts[4] = (0.04, -0.36, -0.14)

    # Optional in-plane rotation (e.g., H horizontal vs U/V, G horizontal vs L)
    if abs(rotate_deg) > 1e-3:
        rad = math.radians(rotate_deg)
        c, s = math.cos(rad), math.sin(rad)
        pts = [(x * c - y * s, x * s + y * c, z) for (x, y, z) in pts]

    if rng is not None and jitter > 0:
        # Subtle wrist-anchor preserving jitter on joints
        pts = [
            (x, y, z) if i == 0 else (
                x + rng.gauss(0.0, jitter),
                y + rng.gauss(0.0, jitter),
                z + rng.gauss(0.0, jitter * 0.7),
            )
            for i, (x, y, z) in enumerate(pts)
        ]

    return _normalize_hand(pts)


def _pose_for_class(label: str, rng: random.Random) -> List[float]:
    tilt = rng.uniform(-9.0, 9.0)
    hand_b: List[Tuple[float, float, float]] | None = None

    if label == "sign_hello":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=tilt + rng.uniform(-12, 12), spread_factor=1.3, rng=rng)
    elif label == "sign_thank_you":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=18 + tilt, spread_factor=0.75, rng=rng)
    elif label == "sign_please":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=-18 + tilt, spread_factor=0.80, rng=rng)
    elif label == "sign_sorry":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "sign_help":
        hand_a = _make_hand("up", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
        hand_b = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=82 + tilt, rng=rng)
    elif label == "sign_water":
        hand_a = _make_hand("tucked", "extended", "extended", "extended", "curled", rotate_deg=tilt, spread_factor=1.35, rng=rng)
    elif label == "sign_stop":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=tilt, spread_factor=1.25, rng=rng)
    elif label == "sign_yes":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=12 + tilt, rng=rng)
    elif label == "sign_no":
        hand_a = _make_hand("pinch", "pinch", "pinch", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "sign_good":
        hand_a = _make_hand("up", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "sign_ok":
        hand_a = _make_hand("pinch", "pinch", "extended", "extended", "extended", rotate_deg=tilt, spread_factor=1.2, rng=rng)
    elif label == "sign_love":
        hand_a = _make_hand("extended", "extended", "curled", "curled", "extended", rotate_deg=tilt, rng=rng)
    elif label == "sign_more":
        hand_a = _make_hand("pinch", "pinch", "pinch", "pinch", "pinch", rotate_deg=tilt, rng=rng)
        hand_b = _make_hand("pinch", "pinch", "pinch", "pinch", "pinch", rotate_deg=-tilt, rng=rng)
    elif label == "sign_peace":
        hand_a = _make_hand("tucked", "spread_wide", "spread_wide", "curled", "curled", rotate_deg=tilt, spread_factor=1.35, rng=rng)
    elif label == "sign_welcome":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=-42 + tilt, spread_factor=0.9, rng=rng)
    elif label == "sign_wait":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=tilt, spread_factor=1.2, rng=rng)
        hand_b = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=-tilt, spread_factor=1.2, rng=rng)
    elif label == "sign_finish":
        hand_a = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=35 + tilt, spread_factor=1.4, rng=rng)
        hand_b = _make_hand("extended", "extended", "extended", "extended", "extended", rotate_deg=-35 - tilt, spread_factor=1.4, rng=rng)
    elif label == "sign_bad":
        hand_a = _make_hand("down", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "sign_bathroom":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=-18 + tilt, rng=rng)
    elif label == "sign_eat":
        hand_a = _make_hand("pinch", "pinch", "pinch", "pinch", "pinch", rotate_deg=tilt, rng=rng)
    elif label == "sign_come":
        hand_a = _make_hand("tucked", "half", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "sign_phone":
        hand_a = _make_hand("extended", "curled", "curled", "curled", "extended", rotate_deg=24 + tilt, rng=rng)
    elif label == "sign_me":
        hand_a = _make_hand("tucked", "extended", "curled", "curled", "curled", rotate_deg=-72 + tilt, rng=rng)
    elif label == "sign_friend":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
        hand_b = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=-tilt, rng=rng)
    elif label == "letter_a":
        hand_a = _make_hand("extended", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "letter_b":
        hand_a = _make_hand("tucked", "extended", "extended", "extended", "extended", rotate_deg=tilt, spread_factor=0.65, rng=rng)
    elif label == "letter_c":
        hand_a = _make_hand("opposed", "half", "half", "half", "half", rotate_deg=tilt, rng=rng)
    elif label == "letter_d":
        hand_a = _make_hand("pinch", "extended", "half", "half", "half", rotate_deg=tilt, rng=rng)
    elif label == "letter_f":
        hand_a = _make_hand("pinch", "pinch", "extended", "extended", "extended", rotate_deg=tilt, spread_factor=0.95, rng=rng)
    elif label == "letter_g":
        hand_a = _make_hand("extended", "extended", "curled", "curled", "curled", rotate_deg=88 + tilt, rng=rng)
    elif label == "letter_h":
        hand_a = _make_hand("tucked", "extended", "extended", "curled", "curled", rotate_deg=88 + tilt, spread_factor=0.72, rng=rng)
    elif label == "letter_i":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "extended", rotate_deg=tilt, rng=rng)
    elif label == "letter_k":
        hand_a = _make_hand("extended", "extended", "extended", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "letter_l":
        hand_a = _make_hand("extended", "extended", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "letter_o":
        hand_a = _make_hand("pinch", "pinch", "pinch", "half", "half", rotate_deg=tilt, rng=rng)
    elif label == "letter_s":
        hand_a = _make_hand("tucked", "curled", "curled", "curled", "curled", rotate_deg=tilt, rng=rng)
    elif label == "letter_u":
        hand_a = _make_hand("tucked", "extended", "extended", "curled", "curled", rotate_deg=tilt, spread_factor=0.58, rng=rng)
    elif label == "letter_v":
        hand_a = _make_hand("tucked", "spread_wide", "spread_wide", "curled", "curled", rotate_deg=tilt, spread_factor=1.05, rng=rng)
    elif label == "letter_w":
        hand_a = _make_hand("tucked", "extended", "extended", "extended", "curled", rotate_deg=tilt, spread_factor=1.20, rng=rng)
    elif label == "letter_y":
        hand_a = _make_hand("extended", "curled", "curled", "curled", "extended", rotate_deg=tilt, rng=rng)
    else:
        # Realistic non-sign / chaotic / occluded / ambiguous hands for _background
        mode = rng.randrange(4)
        if mode == 0:
            # Random unconstrained hand pose
            states = ["extended", "curled", "half", "pinch"]
            hand_a = _make_hand(
                rng.choice(["extended", "tucked", "opposed"]),
                rng.choice(states),
                rng.choice(states),
                rng.choice(["extended", "curled", "half"]),
                rng.choice(["extended", "curled", "half"]),
                rotate_deg=rng.uniform(-160, 160),
                rng=rng,
                jitter=0.09,
            )
        elif mode == 1:
            # Upside-down or extreme edge tilt non-sign resting hand
            hand_a = _make_hand("tucked", "half", "half", "curled", "curled", rotate_deg=rng.uniform(110, 175), rng=rng, jitter=0.06)
        elif mode == 2:
            # Near-zero / severely occluded noise
            hand_a = [(0.0, 0.0, 0.0)] + [(rng.gauss(0.0, 0.15), rng.gauss(0.0, 0.15), rng.gauss(0.0, 0.08)) for _ in range(20)]
        else:
            # Random Gaussian hand landmark perturbation
            hand_a = _make_hand("extended", "extended", "curled", "extended", "curled", rotate_deg=rng.uniform(-50, 50), rng=rng, jitter=0.08)

    vec = [0.0] * INPUT_DIM
    for i, (x, y, z) in enumerate(hand_a):
        vec[i * 3] = x
        vec[i * 3 + 1] = y
        vec[i * 3 + 2] = z
    if hand_b is not None:
        for i, (x, y, z) in enumerate(hand_b):
            vec[63 + i * 3] = x
            vec[63 + i * 3 + 1] = y
            vec[63 + i * 3 + 2] = z
    return vec


def train_mlp(labels: List[str]) -> Tuple[List[List[float]], List[float], List[List[float]], List[float]]:
    rng = random.Random(20261210)
    num_classes = len(labels)

    samples_x: List[List[float]] = []
    samples_y: List[int] = []

    for c_idx, lbl in enumerate(labels):
        count = 60 if lbl == BACKGROUND_LABEL else 18
        for _ in range(count):
            samples_x.append(_pose_for_class(lbl, rng))
            samples_y.append(c_idx)

    # Compute normalized class prototypes for smart initialization of W1 so convergence is fast
    centroids = [[0.0] * INPUT_DIM for _ in range(num_classes)]
    counts = [0] * num_classes
    for x, y in zip(samples_x, samples_y):
        counts[y] += 1
        c = centroids[y]
        for j in range(INPUT_DIM):
            c[j] += x[j]
    for y in range(num_classes):
        inv = 1.0 / max(1, counts[y])
        for j in range(INPUT_DIM):
            centroids[y][j] *= inv

    # W1 shape [HIDDEN_DIM, INPUT_DIM], b1 [HIDDEN_DIM]
    W1 = [[0.0] * INPUT_DIM for _ in range(HIDDEN_DIM)]
    b1 = [0.0] * HIDDEN_DIM
    for h in range(HIDDEN_DIM):
        if h < num_classes:
            norm = math.sqrt(sum(v * v for v in centroids[h])) + 1e-6
            for j in range(INPUT_DIM):
                W1[h][j] = (centroids[h][j] / norm) * 0.45 + rng.gauss(0.0, 0.03)
        else:
            for j in range(INPUT_DIM):
                W1[h][j] = rng.gauss(0.0, 0.08)

    # W2 shape [num_classes, HIDDEN_DIM], b2 [num_classes]
    W2 = [[rng.gauss(0.0, 0.06) for _ in range(HIDDEN_DIM)] for _ in range(num_classes)]
    b2 = [0.0] * num_classes
    for c in range(min(num_classes, HIDDEN_DIM)):
        W2[c][c] = 1.2

    # Adam optimizer state
    lr = 0.025
    beta1, beta2, eps = 0.9, 0.999, 1e-8
    l2_reg = 1e-4

    mW1 = [[0.0] * INPUT_DIM for _ in range(HIDDEN_DIM)]
    vW1 = [[0.0] * INPUT_DIM for _ in range(HIDDEN_DIM)]
    mb1 = [0.0] * HIDDEN_DIM
    vb1 = [0.0] * HIDDEN_DIM
    mW2 = [[0.0] * HIDDEN_DIM for _ in range(num_classes)]
    vW2 = [[0.0] * HIDDEN_DIM for _ in range(num_classes)]
    mb2 = [0.0] * num_classes
    vb2 = [0.0] * num_classes

    n = len(samples_x)
    indices = list(range(n))
    step = 0
    epochs = 28

    for epoch in range(epochs):
        rng.shuffle(indices)
        batch_size = 64
        for start in range(0, n, batch_size):
            batch = indices[start : start + batch_size]
            bs = len(batch)
            step += 1

            gW1 = [[0.0] * INPUT_DIM for _ in range(HIDDEN_DIM)]
            gb1 = [0.0] * HIDDEN_DIM
            gW2 = [[0.0] * HIDDEN_DIM for _ in range(num_classes)]
            gb2 = [0.0] * num_classes

            for idx in batch:
                x = samples_x[idx]
                y_true = samples_y[idx]

                # Forward layer 1
                z1 = [0.0] * HIDDEN_DIM
                h1 = [0.0] * HIDDEN_DIM
                for h in range(HIDDEN_DIM):
                    row = W1[h]
                    acc = b1[h]
                    for j in range(INPUT_DIM):
                        acc += row[j] * x[j]
                    z1[h] = acc
                    h1[h] = acc if acc > 0.0 else 0.0

                # Forward layer 2 + softmax
                logits = [0.0] * num_classes
                max_l = -1e9
                for c in range(num_classes):
                    row = W2[c]
                    acc = b2[c]
                    for h in range(HIDDEN_DIM):
                        acc += row[h] * h1[h]
                    logits[c] = acc
                    if acc > max_l:
                        max_l = acc

                exps = [math.exp(l - max_l) for l in logits]
                sum_e = sum(exps)
                probs = [e / sum_e for e in exps]

                # Backward
                d_logits = probs[:]
                d_logits[y_true] -= 1.0

                dh1 = [0.0] * HIDDEN_DIM
                for c in range(num_classes):
                    dl = d_logits[c]
                    gb2[c] += dl
                    w2c = W2[c]
                    gw2c = gW2[c]
                    for h in range(HIDDEN_DIM):
                        gw2c[h] += dl * h1[h]
                        dh1[h] += dl * w2c[h]

                for h in range(HIDDEN_DIM):
                    if z1[h] > 0.0:
                        dz = dh1[h]
                        gb1[h] += dz
                        gw1h = gW1[h]
                        for j in range(INPUT_DIM):
                            gw1h[j] += dz * x[j]

            inv_bs = 1.0 / bs
            b1_corr = 1.0 - (beta1 ** step)
            b2_corr = 1.0 - (beta2 ** step)
            cur_lr = lr * (0.95 ** epoch)

            for c in range(num_classes):
                g = gb2[c] * inv_bs
                mb2[c] = beta1 * mb2[c] + (1.0 - beta1) * g
                vb2[c] = beta2 * vb2[c] + (1.0 - beta2) * (g * g)
                b2[c] -= cur_lr * (mb2[c] / b1_corr) / (math.sqrt(vb2[c] / b2_corr) + eps)

                w2c = W2[c]
                gw2c = gW2[c]
                mw2c = mW2[c]
                vw2c = vW2[c]
                for h in range(HIDDEN_DIM):
                    g = gw2c[h] * inv_bs + l2_reg * w2c[h]
                    mw2c[h] = beta1 * mw2c[h] + (1.0 - beta1) * g
                    vw2c[h] = beta2 * vw2c[h] + (1.0 - beta2) * (g * g)
                    w2c[h] -= cur_lr * (mw2c[h] / b1_corr) / (math.sqrt(vw2c[h] / b2_corr) + eps)

            for h in range(HIDDEN_DIM):
                g = gb1[h] * inv_bs
                mb1[h] = beta1 * mb1[h] + (1.0 - beta1) * g
                vb1[h] = beta2 * vb1[h] + (1.0 - beta2) * (g * g)
                b1[h] -= cur_lr * (mb1[h] / b1_corr) / (math.sqrt(vb1[h] / b2_corr) + eps)

                w1h = W1[h]
                gw1h = gW1[h]
                mw1h = mW1[h]
                vw1h = vW1[h]
                for j in range(INPUT_DIM):
                    g = gw1h[j] * inv_bs + l2_reg * w1h[j]
                    mw1h[j] = beta1 * mw1h[j] + (1.0 - beta1) * g
                    vw1h[j] = beta2 * vw1h[j] + (1.0 - beta2) * (g * g)
                    w1h[j] -= cur_lr * (mw1h[j] / b1_corr) / (math.sqrt(vw1h[j] / b2_corr) + eps)

    # Evaluate on fresh unseen augmented validation split
    val_rng = random.Random(99999)
    correct = 0
    total = 0
    bg_rejected = 0
    bg_total = 0
    for c_idx, lbl in enumerate(labels):
        for _ in range(8):
            x = _pose_for_class(lbl, val_rng)
            h1 = [max(0.0, b1[h] + sum(W1[h][j] * x[j] for j in range(INPUT_DIM))) for h in range(HIDDEN_DIM)]
            logits = [b2[c] + sum(W2[c][h] * h1[h] for h in range(HIDDEN_DIM)) for c in range(num_classes)]
            pred = max(range(num_classes), key=lambda c: logits[c])
            total += 1
            if pred == c_idx:
                correct += 1
            if lbl == BACKGROUND_LABEL:
                bg_total += 1
                if pred == c_idx:
                    bg_rejected += 1
    print(f"Validation accuracy across {num_classes} classes: {correct}/{total} ({100.0 * correct / total:.1f}%), background rejection: {bg_rejected}/{bg_total}")
    return W1, b1, W2, b2


# ---------------------------------------------------------------------------
# Pure-Python Little-Endian FlatBuffers Serializer for TFLite Schema v3
# ---------------------------------------------------------------------------
class FlatBufferBuilder:
    def __init__(self) -> None:
        self.buf = bytearray()
        self.vtables: List[bytes] = []
        self._cur_vtable: List[int | None] = []
        self._table_start_from_end: int = 0

    def pos(self) -> int:
        # Distance from end of buffer (prepending from back via reversed writes or writing backwards)
        # We build forward or backward? Standard FlatBuffers writes from back to front!
        # Using a reverse bytearray or prepending: writing backward into a growable chunk is easiest with end-relative offsets.
        return len(self.buf)

    def _pad(self, align: int) -> None:
        while (len(self.buf) % align) != 0:
            self.buf.append(0)

    def prepend_bytes(self, data: bytes) -> None:
        self.buf.extend(data[::-1])  # stored backwards until finalized

    def prep_size(self, size: int, additional_bytes: int = 0) -> None:
        # Align so after pushing additional_bytes, len(self.buf) % size == 0
        rem = (len(self.buf) + additional_bytes) % size
        if rem != 0:
            self.buf.extend(b"\x00" * (size - rem))

    def push_uint8(self, v: int) -> None:
        self.buf.extend(struct.pack("<B", v)[::-1])

    def push_int8(self, v: int) -> None:
        self.buf.extend(struct.pack("<b", v)[::-1])

    def push_uint16(self, v: int) -> None:
        self.prep_size(2)
        self.buf.extend(struct.pack("<H", v)[::-1])

    def push_int32(self, v: int) -> None:
        self.prep_size(4)
        self.buf.extend(struct.pack("<i", v)[::-1])

    def push_uint32(self, v: int) -> None:
        self.prep_size(4)
        self.buf.extend(struct.pack("<I", v)[::-1])

    def push_float32(self, v: float) -> None:
        self.prep_size(4)
        self.buf.extend(struct.pack("<f", v)[::-1])

    def push_uoffset_rel(self, target_pos: int) -> None:
        self.prep_size(4)
        offset = len(self.buf) + 4 - target_pos
        assert offset > 0
        self.buf.extend(struct.pack("<I", offset)[::-1])

    def create_string(self, s: str) -> int:
        raw = s.encode("utf-8")
        self.prep_size(4, len(raw) + 1)
        self.push_uint8(0)
        self.prepend_bytes(raw)
        self.push_uint32(len(raw))
        return len(self.buf)

    def create_byte_vector(self, raw: bytes, align: int = 16) -> int:
        self.prep_size(max(4, align), len(raw))
        self.prepend_bytes(raw)
        self.push_uint32(len(raw))
        return len(self.buf)

    def create_int32_vector(self, vals: Sequence[int]) -> int:
        self.prep_size(4, 4 * len(vals))
        for v in reversed(vals):
            self.push_int32(v)
        self.push_uint32(len(vals))
        return len(self.buf)

    def create_offset_vector(self, offsets: Sequence[int]) -> int:
        self.prep_size(4, 4 * len(offsets))
        for off in reversed(offsets):
            self.push_uoffset_rel(off)
        self.push_uint32(len(offsets))
        return len(self.buf)

    def start_table(self, num_fields: int) -> None:
        self._cur_vtable = [None] * num_fields
        self._table_start_from_end = len(self.buf)

    def add_int8(self, slot: int, v: int, default: int = 0) -> None:
        if v != default:
            self.push_int8(v)
            self._cur_vtable[slot] = len(self.buf)

    def add_uint8(self, slot: int, v: int, default: int = 0) -> None:
        if v != default:
            self.push_uint8(v)
            self._cur_vtable[slot] = len(self.buf)

    def add_int32(self, slot: int, v: int, default: int = 0) -> None:
        if v != default:
            self.push_int32(v)
            self._cur_vtable[slot] = len(self.buf)

    def add_uint32(self, slot: int, v: int, default: int = 0) -> None:
        if v != default:
            self.push_uint32(v)
            self._cur_vtable[slot] = len(self.buf)

    def add_float32(self, slot: int, v: float, default: float = 0.0) -> None:
        if v != default:
            self.push_float32(v)
            self._cur_vtable[slot] = len(self.buf)

    def add_offset(self, slot: int, target_pos: int) -> None:
        self.push_uoffset_rel(target_pos)
        self._cur_vtable[slot] = len(self.buf)

    def end_table(self) -> int:
        # Reserve int32 soffset placeholder, align table contents first
        self.push_int32(0)
        table_end = len(self.buf)
        table_size = table_end - self._table_start_from_end

        # Trim trailing unused slots
        vslots = self._cur_vtable[:]
        while vslots and vslots[-1] is None:
            vslots.pop()

        vtable_entries = [4 + 2 * len(vslots), table_size]
        for field_pos in vslots:
            if field_pos is None:
                vtable_entries.append(0)
            else:
                vtable_entries.append(table_end - field_pos)

        vtable_raw = struct.pack("<" + "H" * len(vtable_entries), *vtable_entries)
        self.prep_size(2)
        vtable_pos = len(self.buf) + len(vtable_raw)
        self.prepend_bytes(vtable_raw)
        assert len(self.buf) == vtable_pos

        # Patch soffset at table_end (relative: table_end - vtable_pos is negative, wait:
        # In FlatBuffers, soffset = table_pos_from_front - vtable_pos_from_front = (len - table_end) - (len - vtable_pos) = vtable_pos - table_end)
        soffset = vtable_pos - table_end
        # Remember self.buf is reversed right now! So index in reversed buf for table_end (last 4 bytes before vtable) is [table_end - 4 : table_end]
        self.buf[table_end - 4 : table_end] = struct.pack("<i", soffset)[::-1]
        return table_end

    def finish(self, root_table_pos: int, file_identifier: str) -> bytes:
        assert len(file_identifier) == 4
        # Root offset + 4-byte file identifier must align buffer tail properly
        self.prep_size(16, 8)
        self.prepend_bytes(file_identifier.encode("ascii"))
        self.push_uoffset_rel(root_table_pos)
        return bytes(self.buf[::-1])


def export_tflite(
    labels: List[str],
    W1: List[List[float]],
    b1: List[float],
    W2: List[List[float]],
    b2: List[float],
    out_path: pathlib.Path,
) -> None:
    fb = FlatBufferBuilder()
    num_classes = len(labels)

    def pack_floats(vals: List[float]) -> bytes:
        return struct.pack("<" + "f" * len(vals), *vals)

    raw_w1 = pack_floats([v for row in W1 for v in row])
    raw_b1 = pack_floats(b1)
    raw_w2 = pack_floats([v for row in W2 for v in row])
    raw_b2 = pack_floats(b2)

    # Buffers: [0] = empty, [1]=W1, [2]=b1, [3]=W2, [4]=b2
    def build_buffer(raw: bytes | None) -> int:
        data_pos = fb.create_byte_vector(raw, align=16) if raw is not None else None
        fb.start_table(1)
        if data_pos is not None:
            fb.add_offset(0, data_pos)
        return fb.end_table()

    buf_offsets = [
        build_buffer(None),
        build_buffer(raw_w1),
        build_buffer(raw_b1),
        build_buffer(raw_w2),
        build_buffer(raw_b2),
    ]
    buffers_vec = fb.create_offset_vector(buf_offsets)

    # OperatorCodes: [0] = FULLY_CONNECTED (9), [1] = SOFTMAX (25)
    def build_opcode(code: int) -> int:
        fb.start_table(4)
        fb.add_int8(0, code, default=0)
        fb.add_int32(2, 1, default=1)
        fb.add_int32(3, code, default=0)
        return fb.end_table()

    opcodes_vec = fb.create_offset_vector([build_opcode(9), build_opcode(25)])

    # Tensors:
    # 0: input [1, 126] (buf 0)
    # 1: W1 [48, 126] (buf 1)
    # 2: b1 [48] (buf 2)
    # 3: hidden [1, 48] (buf 0)
    # 4: W2 [41, 48] (buf 3)
    # 5: b2 [41] (buf 4)
    # 6: logits [1, 41] (buf 0)
    # 7: probs [1, 41] (buf 0)
    def build_tensor(name: str, shape: List[int], buffer_idx: int) -> int:
        name_pos = fb.create_string(name)
        shape_pos = fb.create_int32_vector(shape)
        fb.start_table(4)
        fb.add_offset(0, shape_pos)
        fb.add_int8(1, 0, default=0)  # FLOAT32 = 0
        fb.add_uint32(2, buffer_idx, default=0)
        fb.add_offset(3, name_pos)
        return fb.end_table()

    tensor_offsets = [
        build_tensor("landmarks_126", [1, INPUT_DIM], 0),
        build_tensor("fc1_weights", [HIDDEN_DIM, INPUT_DIM], 1),
        build_tensor("fc1_bias", [HIDDEN_DIM], 2),
        build_tensor("fc1_relu_out", [1, HIDDEN_DIM], 0),
        build_tensor("fc2_weights", [num_classes, HIDDEN_DIM], 3),
        build_tensor("fc2_bias", [num_classes], 4),
        build_tensor("fc2_logits", [1, num_classes], 0),
        build_tensor("sign_probs", [1, num_classes], 0),
    ]
    tensors_vec = fb.create_offset_vector(tensor_offsets)

    def build_fc_op(in_idx: int, w_idx: int, b_idx: int, out_idx: int, activation: int) -> int:
        fb.start_table(4)
        fb.add_int8(0, activation, default=0)  # 1 = RELU, 0 = NONE
        opts_pos = fb.end_table()

        in_vec = fb.create_int32_vector([in_idx, w_idx, b_idx])
        out_vec = fb.create_int32_vector([out_idx])
        fb.start_table(5)
        fb.add_uint32(0, 0, default=0)  # opcode_index = 0 (FULLY_CONNECTED)
        fb.add_offset(1, in_vec)
        fb.add_offset(2, out_vec)
        fb.add_uint8(3, 8, default=0)   # BuiltinOptions.FullyConnectedOptions = 8
        fb.add_offset(4, opts_pos)
        return fb.end_table()

    def build_softmax_op(in_idx: int, out_idx: int) -> int:
        fb.start_table(1)
        fb.add_float32(0, 1.0, default=0.0)  # beta = 1.0
        opts_pos = fb.end_table()

        in_vec = fb.create_int32_vector([in_idx])
        out_vec = fb.create_int32_vector([out_idx])
        fb.start_table(5)
        fb.add_uint32(0, 1, default=0)  # opcode_index = 1 (SOFTMAX)
        fb.add_offset(1, in_vec)
        fb.add_offset(2, out_vec)
        fb.add_uint8(3, 9, default=0)   # BuiltinOptions.SoftmaxOptions = 9
        fb.add_offset(4, opts_pos)
        return fb.end_table()

    ops_vec = fb.create_offset_vector([
        build_fc_op(0, 1, 2, 3, activation=1),  # RELU
        build_fc_op(3, 4, 5, 6, activation=0),  # NONE
        build_softmax_op(6, 7),
    ])

    sg_inputs = fb.create_int32_vector([0])
    sg_outputs = fb.create_int32_vector([7])
    sg_name = fb.create_string("main")
    fb.start_table(5)
    fb.add_offset(0, tensors_vec)
    fb.add_offset(1, sg_inputs)
    fb.add_offset(2, sg_outputs)
    fb.add_offset(3, ops_vec)
    fb.add_offset(4, sg_name)
    sg_pos = fb.end_table()
    subgraphs_vec = fb.create_offset_vector([sg_pos])

    desc_pos = fb.create_string("SignWave ASL Landmark MLP v1 (40 signs + _background)")
    fb.start_table(5)
    fb.add_uint32(0, 3, default=0)  # TFLite schema version = 3
    fb.add_offset(1, opcodes_vec)
    fb.add_offset(2, subgraphs_vec)
    fb.add_offset(3, desc_pos)
    fb.add_offset(4, buffers_vec)
    model_pos = fb.end_table()

    tflite_bytes = fb.finish(model_pos, "TFL3")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(tflite_bytes)
    sha = hashlib.sha256(tflite_bytes).hexdigest()
    print(f"Wrote {out_path} ({len(tflite_bytes)} bytes), SHA-256: {sha}")


def main() -> None:
    dictionary = json.loads(DICT_PATH.read_text(encoding="utf-8"))
    labels = [entry["id"] for entry in dictionary] + [BACKGROUND_LABEL]
    assert len(labels) == 41, f"Expected 41 labels, got {len(labels)}"
    W1, b1, W2, b2 = train_mlp(labels)
    export_tflite(labels, W1, b1, W2, b2, MODEL_OUT_PATH)


if __name__ == "__main__":
    main()
