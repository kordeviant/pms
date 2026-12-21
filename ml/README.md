# On-Device Lightweight Persian SMS ML Pipeline (`ml/`)

Trains and exports **tiny, quantized (INT8), 100%-offline** models for `:core-ai` (`app/src/main/assets/pms_ai_model.bin`).

## What the Model Predicts
1. **`expiry_intent` (6 classes):** `NO_EXPIRY`, `SAME_DAY`, `TOMORROW`, `RELATIVE_DAYS`, `WEEKDAY`, `EXPLICIT_DATE`
   - Uses hashed word + character n-gram (3–5) features with surrounding-context awareness (learns general Persian morphology & intent instead of brittle fixed phrases).
2. **`category` (9 classes):** `RIDE`, `FOOD`, `SUPERMARKET`, `SHOPPING`, `TRAVEL`, `ENTERTAINMENT`, `TELECOM`, `FINTECH`, `GENERAL`
3. **`is_promo` (binary):** Distinguishes promotional discount SMS from OTP, bank, and general non-promo texts.

## Privacy Rules
- **NEVER commit raw SMS corpora** (keep raw/temp dumps strictly in `/tmp/` and delete immediately after training).
- Only commit:
  - Training & evaluation scripts (`ml/train_promo_ml.py`)
  - Synthetic unseen challenge evaluation set (`ml/eval_unseen_persian.json`)
  - Quantized hashed-feature weights (`app/src/main/assets/pms_ai_model.bin`, non-reversible)
  - Evaluation metrics report (`ml/metrics.json`)

## Running Training
```bash
# Train from synthetic + optional local redacted JSONL corpus (/tmp/redacted_sms.jsonl)
python3 ml/train_promo_ml.py \
  --corpus /tmp/redacted_sms.jsonl \
  --eval-unseen ml/eval_unseen_persian.json \
  --out app/src/main/assets/pms_ai_model.bin \
  --metrics ml/metrics.json
```

## Binary Format (`PMSM` v1)
- Magic: `PMSM` (4 bytes), Version: `uint32` (`1`)
- Feature dim: `uint32` (`D`, shared Murmur-style FNV-1a 32-bit hashing trick)
- For each task (`is_promo`, `expiry_intent`, `category`):
  - `nameLen` (`uint16`) + UTF-8 `name`
  - `numClasses` (`uint32`)
  - For each class: `labelLen` (`uint16`) + UTF-8 `label`
  - `bias`: `numClasses * float32`
  - `weights_scale`: `numClasses * float32` (per-class symmetric INT8 quantization scale)
  - `weights_int8`: `numClasses * D * int8`

## Future Upgrade Path
The Kotlin runtime implements `OnDeviceAiModel` in `:core-ai`. If you later collect a larger manually-labeled dataset and fine-tune a Persian DistilBERT / XLM-R ONNX model on GPU, export it to `model.onnx` and swap the implementation behind `OnDeviceAiModel` with zero changes to `:app` or `:core-storage`.
