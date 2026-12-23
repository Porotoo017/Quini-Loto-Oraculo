#!/usr/bin/env python3
"""Motor estadístico de referencia (Python) para Quini 6 y Loto Plus (Argentina).
Uso: python3 python/oraculo_engine.py --juego quini6 --modalidad Tradicional
Regla inquebrantable: no predice el azar ni promete ganancias.
"""
import argparse
import csv
import json
import math
from pathlib import Path
from typing import List, Dict

import numpy as np


def cargar_sorteos(juego: str, modalidad: str, solo_era_actual_loto: bool = True) -> List[Dict]:
    path = Path("data") / ("quini6.csv" if juego == "quini6" else "loto.csv")
    rows = []
    with path.open("r", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            if r["modalidad"] != modalidad:
                continue
            conc = int(r["concurso"])
            if juego == "loto" and solo_era_actual_loto and conc < 3511:
                continue
            nums = [int(r[f"n{i}"]) for i in range(1, 7)]
            rows.append({"fecha": r["fecha"], "concurso": conc, "nums": nums})
    rows.sort(key=lambda x: x["concurso"])
    return rows


def minmax(arr: np.ndarray) -> np.ndarray:
    span = float(arr.max() - arr.min())
    return np.full_like(arr, 0.5) if span < 1e-12 else (arr - arr.min()) / span


def analizar(juego: str, modalidad: str, pool: int = 46, mc_samples: int = 100_000) -> Dict:
    draws = cargar_sorteos(juego, modalidad)
    n = len(draws)
    freq = np.zeros(pool, dtype=float)
    last_idx = np.full(pool, -1, dtype=int)
    trans = np.full((pool, pool), 0.05, dtype=float)
    for t, d in enumerate(draws):
        for v in d["nums"]:
            freq[v] += 1
            last_idx[v] = t
        if t > 0:
            for a in draws[t - 1]["nums"]:
                for b in d["nums"]:
                    trans[a, b] += 1

    last_nums = draws[-1]["nums"]
    expected_gap = pool / 6.0
    m_freq = minmax((freq + 1.0) / (n + pool))
    m_rec = minmax(np.array([1.0 - math.exp(-(((n - 1 - last_idx[v]) if last_idx[v] >= 0 else n) / expected_gap) * 0.85) for v in range(pool)]))
    m_markov = minmax(trans[last_nums].mean(axis=0))

    rng = np.random.default_rng(42)
    probs = (freq + 2.0) / (n * 6.0 + 2.0 * pool)
    mc_counts = np.zeros(pool, dtype=float)
    for _ in range(mc_samples // 1000):
        for _k in range(1000):
            mc_counts[rng.choice(pool, size=6, replace=False, p=probs)] += 1
    m_mc = minmax(mc_counts)

    ensemble = 0.30 * m_freq + 0.20 * m_rec + 0.25 * m_markov + 0.25 * m_mc
    top6 = sorted(int(i) for i in np.argsort(-ensemble)[:6])
    return {
        "juego": juego,
        "modalidad": modalidad,
        "sorteos_analizados": n,
        "rango_fechas": [draws[0]["fecha"], draws[-1]["fecha"]],
        "sugerencia_top6": [f"{x:02d}" for x in top6],
        "nota": "Ranking estadístico; probabilidad teórica 6/46 = 1 en 9.366.819."
    }


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--juego", choices=["quini6", "loto"], default="quini6")
    ap.add_argument("--modalidad", default="Tradicional")
    args = ap.parse_args()
    print(json.dumps(analizar(args.juego, args.modalidad), indent=2, ensure_ascii=False))
