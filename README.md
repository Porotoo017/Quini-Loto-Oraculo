# Quini-Loto Oráculo (Argentina) — v1.0.0

Aplicación Android nativa (Kotlin + Jetpack Compose + Room + WorkManager) de análisis estadístico avanzado, generación de jugadas y control automático de apuestas para **Quini 6** y **Loto Plus** de Argentina, con motor de referencia en Python.

## Descarga directa (APK Android)
https://github.com/Porotoo017/Quini-Loto-Oraculo/releases/download/v1.0.0/Quini-Loto-Oraculo.apk

## Datos 100% Reales (0% sintético)
- **Quini 6**: `data/quini6.csv` — **6.764 registros · 1.691 concursos (1748–3438)**, `2010-07-11` al `2026-12-27` (`observatoriodesorteos.com.ar/data/quini6.csv`, respaldo `gustavopaine/quini6_lab`).
- **Loto Plus**: `data/loto.csv` — **2.854 registros · 806 concursos (3142–3947)**, `2018-11-18` al `2026-12-26` (`observatoriodesorteos.com.ar/data/loto.csv`).
- **Auto-actualización en vivo**: `nfgalindez-aiko.github.io/sorteos-ar/data/quini6/latest.json` y `.../data/lotoplus/latest.json` (validación doble fuente A+B + fecha y pozo del próximo sorteo) vía `WorkManager` cada 12 horas.

### Hallazgo oficial de reglamento (Loto Plus)
A partir del **sorteo #3511 (22/10/2022)**, Loto Plus modificó su pool de `00–41` (42 números, `1 en 5.245.786`) a **`00–45` (46 números, `1 en 9.366.819`)**, agregó la modalidad **Match** y el **Número Plus (0–9)**. Los sorteos se realizan **miércoles y sábados**. La app permite filtrar por la era actual (`>= 3511`) para evitar distorsiones estadísticas.

## Motor de Scoring (12 Métodos)
1. Frecuencia histórica (global + modalidad, suavizado Laplace)
2. Recencia (atraso relativo al intervalo esperado `N/6`)
3. Cadena de Markov de 1° orden
4. Patrones (co-ocurrencia de pares/tríos)
5. Monte Carlo (100.000 sorteos determinísticos)
6. Dispersión (z-score hipergeométrico)
7. Momentum reciente (30 vs 120 sorteos)
8. Entropía contextual (Shannon sobre gaps)
9. Red Neuronal (MLP `6→8→1`, split temporal estricto)
10. Random Forest (100 árboles bootstrap, split temporal)
11. Algoritmo Genético (optimización evolutiva causal de pesos)
12. Stacking (meta-regresión logística regularizada)

## Transparencia Estadística
El **Oráculo NO predice el azar**. Quini 6 y Loto Plus (6 de 46) tienen probabilidad teórica exacta de **1 en 9.366.819** por jugada simple y esperanza de **0,7826 aciertos** por sorteo. El backtest walk-forward integrado verifica honestamente que el rendimiento converge al azar teórico. Los cálculos de costo/premios viven aislados en el módulo de Control de Jugadas.

## Juego Responsable
Solo para mayores de 18 años. Línea de ayuda LOTBA: **0800-666-6006** · PBA: **0800-444-4000**.
