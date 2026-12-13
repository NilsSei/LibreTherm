# Thermal SR v6c — v7 教 v6 的三種大小（2026-12-13）

整體計畫：`../android2/PLAN_QUALITY_1213.md` 第 4 項。

## 動機
- v7（f64c24，NPU 專用）比出貨的 v6 高 0.26–0.44 dB，但只有 160×120 的 NPU 跑得動：
  沒有 NPU 的手機、電腦版、Tiny 256×192（NPU 上 v7 估 55 ms）都還是 v6。
- 讓 v6 的三種大小（full 64、medium 48、lite 32；10 層，3 幀）向 v7 學，App 端架構不用改，直接換權重。

## 做法（`colab/v6c/`）
- 起點：App 出貨的 v6 各大小（ncnn → pth：`scripts/ncnn_to_pth.py`；同尺寸 `grow_srvgg.py` = RepSRVGG 形式）。
- 老師：v7 f64c24_fin 10k，折回 SRVGGBurst（64/24），**看整個 3 幀 burst**（`train.teacher_burst: true`，
  `thermal_v6.py`；SRVGGBurst 為此註冊進 ARCH_REGISTRY）。取代 v6/v7 用的 v5 RRDB 單幀老師。
- 資料、退化：v6b 的配方（`05_burst_rep_x4.yml`：合成連拍、二階退化 prob 1.0），蒸餾權重 0.5。
- 20k iter，LR cosine 1e-4 → 1e-6，每 2.5k 存一次；三個大小同一張 GPU 並跑。
- 本機：`orchestrate.sh` 每 4 分鐘 poll、每 12 分鐘拉 checkpoint；`watch_v6c.sh` 給使用者看。

## 驗收（`vm_eval.py` → `guard_eval.py`，加 range guard，和 App 一致）
- 四項 PSNR（單純縮小／二階 × 靜止／手持）都 ≥ 同大小出貨 v6 + 0.1 dB。
- B@6 % 不高於同大小 v5。
- 實拍邊緣（兩張 MAG160 `.mgt`）≥ 同大小 v6 的 0.99 倍。

## 通過後
- App 內建三個大小（`assets/model*`）換成 v6c；Tiny 的 NPU 模型（LiteRT + 驍龍 AOT）重新匯出。
- 電腦版同一份 ncnn 模型。
- sr-models 的 256×192 下載包（還是 v4 單幀）——先確認 App 是否支援 3 幀下載包再決定。

## 進度
- 2026-12-13：腳本、起點（自我檢查通過：rep 與 plain 差 ≤ 2.2e-6）備妥，上 Colab。
- 2026-12-13：T4 上三個大小各 20k 跑完（約 1 小時 40 分）。評估（App 的 b01 range guard，最佳 checkpoint）：
  | 大小 | 單純縮小 靜止/手持 | 二階 靜止/手持 | 實拍邊緣 | 判定 |
  |---|---|---|---|---|
  | full 15k | +0.12 / +0.07 | +0.09 / +0.04 | 1.025 vs 1.022 | ✗ |
  | medium 20k | +0.09 / +0.07 | +0.02 / +0.02 | 1.021 vs 1.017 | ✗ |
  | lite 15k | +0.06 / +0.05 | +0.01 / +0.01 | 1.018 vs 1.016 | ✗ |
  （PSNR 為對同大小出貨 v6 的 dB 差；B@6 % 三個大小都遠低於 v5，邊緣都過。）
  四項 PSNR 全部變好但都不到 +0.1 dB，**未通過，不換進 App**。老師 v7 比 v6 高 0.44 dB，學生只吃到 0.02–0.12：
  瓶頸是 v6 各大小的容量，不是老師。checkpoint 與評估檔在本機 `~/.cache/mv_work/v6c/`（不進 git）。
