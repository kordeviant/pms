#!/usr/bin/env python3
"""
Lightweight, zero-dependency (NumPy only) trainer & INT8 quantizer for PromoManagementSystem (:core-ai).

Trains 3 multi-class/binary linear models over shared FNV-1a hashed word + character n-gram features:
  1. is_promo      (binary: NOT_PROMO vs PROMO)
  2. expiry_intent (6 classes: NO_EXPIRY, SAME_DAY, TOMORROW, RELATIVE_DAYS, WEEKDAY, EXPLICIT_DATE)
  3. category      (9 classes: RIDE, FOOD, SUPERMARKET, SHOPPING, TRAVEL, ENTERTAINMENT, TELECOM, FINTECH, GENERAL)

NOTE: Hashing MUST match Kotlin's FeatureHasher.kt bit-for-bit (FNV-1a 32-bit over UTF-8 bytes).
"""
import argparse
import json
import math
import os
import random
import re
import struct
from collections import Counter
import numpy as np

FEATURE_DIM = 8192  # compact enough for ~100-150 KB INT8 binary, expressive enough for Persian n-grams
ZERO_WIDTH = set(["\u200b", "\u200c", "\u200d", "\ufeff"])

EXPIRY_LABELS = ["NO_EXPIRY", "SAME_DAY", "TOMORROW", "RELATIVE_DAYS", "WEEKDAY", "EXPLICIT_DATE"]
CATEGORY_LABELS = ["RIDE", "FOOD", "SUPERMARKET", "SHOPPING", "TRAVEL", "ENTERTAINMENT", "TELECOM", "FINTECH", "GENERAL"]
PROMO_LABELS = ["NOT_PROMO", "PROMO"]

JALALI_MONTHS = ["فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"]
WEEKDAYS = ["شنبه", "یکشنبه", "دوشنبه", "سه شنبه", "چهارشنبه", "پنجشنبه", "جمعه"]


def normalize_text(s: str) -> str:
    out = []
    for ch in s:
        o = ord(ch)
        if 0x06F0 <= o <= 0x06F9:
            out.append(chr(ord('0') + (o - 0x06F0)))
        elif 0x0660 <= o <= 0x0669:
            out.append(chr(ord('0') + (o - 0x0660)))
        elif ch in ('ي', 'ى', 'ئ'):
            out.append('ی')
        elif ch == 'ك':
            out.append('ک')
        elif ch == 'ة':
            out.append('ه')
        elif ch in ('٬', '،'):
            out.append(',')
        elif ch == '٫':
            out.append('.')
        elif ch == '٪':
            out.append('%')
        elif 0x064B <= o <= 0x065F or o in (0x0670, 0x0640):
            continue
        elif ch in ZERO_WIDTH:
            out.append(' ')
        else:
            out.append(ch)
    s = "".join(out).lower()
    # Replace URLs & long digit codes with placeholders so model focuses on semantics
    s = re.sub(r'(?:https?://)?[a-z0-9\-]+(?:\.[a-z0-9\-]+)+/\S*', ' <url> ', s)
    s = re.sub(r'\b[a-z][a-z0-9\-_]{5,}\b', lambda m: m.group(0) if m.group(0) in {
        "snapp", "snappfood", "digikala", "digipay", "okala", "tapsi", "torob", "basalam",
        "filimo", "namava", "fidibo", "technolife", "banimode", "discount", "coupon", "promo",
        "voucher", "today", "tonight", "tomorrow", "until", "expires", "valid", "hours", "days",
        "delivery", "shopping", "travel", "hotel", "flight", "ticket", "market", "grocery", "online"
    } else ' <code> ', s)
    s = re.sub(r'\s+', ' ', s).strip()
    return s


def fnv1a_32(text: str) -> int:
    h = 0x811C9DC5
    for b in text.encode("utf-8"):
        h ^= b
        h = (h * 0x01000193) & 0xFFFFFFFF
    return h


def extract_features(raw_text: str, dim: int = FEATURE_DIM) -> dict[int, float]:
    norm = normalize_text(raw_text)
    tokens = norm.split()
    feats: Counter[int] = Counter()

    def add(key: str, w: float = 1.0):
        idx = fnv1a_32(key) % dim
        feats[idx] += w

    for i, tok in enumerate(tokens):
        # Word unigrams (masked digits -> # so "تا 7 روز" and "تا 3 روز" share the exact feature!)
        t_shape = re.sub(r'\d+', '#', tok)
        add(f"w:{t_shape}", 1.5)
        if i + 1 < len(tokens):
            t2 = re.sub(r'\d+', '#', tokens[i + 1])
            add(f"b:{t_shape}_{t2}", 1.2)

        # Character 3-5 n-grams (captures Persian morphology: امشبه، اخرش، فردا، اعتبارتون، رایگان...)
        if len(tok) >= 3 and tok not in ("<url>", "<code>"):
            padded = f"<{t_shape}>"
            L = len(padded)
            for n in (3, 4, 5):
                if L >= n:
                    for j in range(L - n + 1):
                        add(f"c{n}:{padded[j:j+n]}", 0.4)

    # L2 normalize feature vector
    norm_sq = sum(v * v for v in feats.values())
    if norm_sq > 0:
        inv = 1.0 / math.sqrt(norm_sq)
        return {k: v * inv for k, v in feats.items()}
    return {}


def synthetic_seed_examples():
    """Diverse Persian/English seed corpus to guarantee strong coverage even for rare classes."""
    expiry_seeds = {
        "SAME_DAY": [
            "فقط امروز فرصت استفاده از تخفیف", "تا آخر شب اعتبار دارد", "تا پایان امشب مهلت دارید",
            "فقط تا ۱۲ شب", "امشب آخرین فرصته", "تا ساعتی دیگه تموم میشه", "امشبه از دست نده",
            "تا آخر وقت امروز", "فرصت فقط امروز و امشب", "کد ویژه فقط تا شب",
            "چند ساعت تا پایان فرصت", "تا پاسی از شب فعاله", "تا آخر شب سفارش بده",
            "only today", "valid tonight", "expires tonight", "ends today at midnight",
            "تا ۱۲ شب امروز", "مهلت استفاده تا پایان روز", "امشب مهلت تمام میشه"
        ],
        "TOMORROW": [
            "تا فردا شب اعتبار دارد", "فقط تا فردا فرصت خرید", "تا ۱۲ شب فردا فعاله",
            "مهلت استفاده تا فردا", "اعتبار کد تا فردا عصر", "تا فردا ظهر معتبره",
            "این تخفیف فردا تموم میشه", "expires tomorrow", "valid until tomorrow night",
            "از ۱۲ امشب تا ۱۲ شب فردا", "تا فردا میتونی استفاده کنی", "اعتبار تا فردا ساعت ۲۴"
        ],
        "RELATIVE_DAYS": [
            "اعتبار تا ۷ روز", "۳ روز مهلت استفاده", "۲ روز فرصت خرید", "تا ۴۸ ساعت آینده",
            "اعتبار به مدت ۲۴ ساعت", "تا یک هفته معتبر است", "معتبر به مدت ۳ روز",
            "فرصت استفاده تا ۵ روز دیگر", "تا یکی دو روز دیگه فعاله", "مهلت ۴ روزه",
            "اعتبار ۱۰ روز پس از دریافت", "valid for 3 days", "expires in 48 hours",
            "کد با ۲ روز اعتبار", "۷ روز وقت داری سفارش بدی", "تا ۷۲ ساعت معتبر"
        ],
        "WEEKDAY": [
            "تا شنبه شب", "فقط تا چهارشنبه", "تا جمعه شب فرصت دارید", "تا پایان هفته",
            "حداکثر تا آخر هفته", "تخفیف ویژه آخر هفته تا جمعه", "تا پنجشنبه شب مهلت",
            "تا دوشنبه معتبر است", "تا سه شنبه شب", "تا یکشنبه", "مهلت تا آخر هفته جاری",
            "اعتبار تا شنبه صبح", "فقط تا پنجشنبه"
        ],
        "EXPLICIT_DATE": [
            "اعتبار تا ۱۴ اردیبهشت", "تا ۲۶ خرداد", "تا ۲۰ اسفند", "تا پایان آذر",
            "تا آخر دی ماه", "معتبر تا ۱۴۰۵/۱۱/۲۰", "تا تاریخ ۱۴۰۵/۱۰/۳۰", "تا پایان شهریور",
            "اعتبار تا ۱۵ مهر", "تا ۵ فروردین", "تا پایان آبان", "until 2026-12-31",
            "valid until 25 dec", "expires dec 30", "تا ۱۲ بهمن", "تا ۱۸ تیر", "تا ۱۰ مرداد"
        ],
        "NO_EXPIRY": [
            "راس ساعت ۱۲ دیجی‌کالا باش", "راس ساعت ۲۲ امشب حراج شروع میشه",
            "کد تخفیف ویژه شما", "تخفیف ویژه مشتریان وفادار", "ارسال رایگان برای سفارش اول",
            "با کد تخفیف ارزان تر بخر", "۵۰ درصد تخفیف برای خرید بعدی", "تخفیف عالی روی همه محصولات",
            "شروع حراج بزرگ بلک فرایدی در فروشگاه", "هدیه ویژه فروشگاه برای شما فعال شد",
            "کد هدیه دیجی پی برای خرید اقساطی", "تخفیف در سفر با اسنپ", "غذا سفارش بده با تخفیف"
        ],
    }

    category_seeds = {
        "RIDE": ["سفر با اسنپ", "تاکسی اینترنتی", "تخفیف وانت اسنپ", "جابه‌جایی با وانت", "سفر اول تپسی", "موتور و پیک", "اسنپ باکس", "درخواست خودرو", "ride discount", "taxi promo"],
        "FOOD": ["سفارش غذا از اسنپ فود", "رستوران های منتخب", "پیتزا و فست فود", "کافه و شیرینی", "غذای سالم و رژیمی", "ساندویچ و برگر", "food delivery", "restaurant coupon"],
        "SUPERMARKET": ["سوپرمارکت دیجی کالا", "خرید نان و خواربار", "اکالا افق کوروش", "اسنپ اکسپرس", "اسنپ مارکت", "میوه و سبزی تازه", "هایپرمارکت", "grocery off"],
        "SHOPPING": ["فروشگاه آنلاین دیجی کالا", "خرید لباس و پوشاک", "خرید موبایل و گوشی", "لپ تاپ و دیجیتال", "باسلام غرفه", "تکنولایف پرفروش", "بانی مد مد و فشن", "خرید کتاب? نه خرید کفش", "ویتامین و مکمل", "کف سبد خرید", "خرید از فروشگاه", "shopping voucher"],
        "TRAVEL": ["بلیت هواپیما و پرواز", "بلیت قطار", "رزرو هتل و اقامت", "اجاره ویلا اتاقک", "سفر و تور", "اتوبوس بین شهری", "علی بابا جاباما", "flight ticket hotel"],
        "ENTERTAINMENT": ["اشتراک فیلم و سریال", "فیلیمو نماوا", "خرید کتاب فیدیبو طاقچه", "پادکست و موسیقی", "بلیط سینما و کنسرت", "streaming subscription"],
        "TELECOM": ["بسته اینترنت همراه اول", "اینترنت پرسرعت 5G", "خرید مودم گیم", "بسته مکالمه ایرانسل", "دیتا و سیم کارت", "رایتل"],
        "FINTECH": ["خرید اقساطی با دیجی پی", "درگاه اسنپ پی", "وام و اعتبار خرید", "طلای دیجیتال بدون اجرت", "بیمه خودرو ازکی", "کیف پول و کش بک", "ترب پی"],
        "GENERAL": ["کد تخفیف ویژه برای شما", "هدیه ویژه مشتریان", "آفر استثنایی امروز", "کوپن اختصاصی"],
    }

    return expiry_seeds, category_seeds


def weak_label_expiry(text: str) -> str:
    n = normalize_text(text)
    if re.search(r'\d{2,4}[/\-]\d{1,2}[/\-]\d{1,2}', n):
        return "EXPLICIT_DATE"
    for m in JALALI_MONTHS:
        if re.search(rf'(?:تا|اعتبار|پایان|آخر|تاریخ)\s*(?:\d{{1,2}}\s*)?{m}(?![\w\u0600-\u06FF])', n):
            return "EXPLICIT_DATE"
    if re.search(r'\d+\s*(?:روز|ساعت|هفته)\s*(?:مهلت|اعتبار|فرصت)|(?:تا|اعتبار|به\s*مدت|فقط)\s*\d+\s*(?:روز|ساعت|هفته)', n):
        return "RELATIVE_DAYS"
    if re.search(r'(?:تا|فقط\s*تا)\s*(?:\d+\s*شب\s*)?فردا|فردا\s*شب', n):
        return "TOMORROW"
    for wd in WEEKDAYS:
        if re.search(rf'(?:تا|فقط\s*تا)\s*{wd}|{wd}\s*شب|آخر\s*هفته|پایان\s*هفته', n):
            return "WEEKDAY"
    if re.search(r'(?:تا\s*(?:آخر|پایان)?\s*(?:شب|امشب|امروز)|فقط\s*(?:امروز|امشب)|امشبه|آخر\s*وقت|ساعتی\s*دیگه|پاسی\s*از\s*شب)', n) and not re.search(r'راس\s*ساعت\s*\d+\s*(?:امشب)?\s*(?:شروع|دیجی|باش)', n):
        return "SAME_DAY"
    return "NO_EXPIRY"


def weak_label_category(text: str) -> str:
    n = normalize_text(text)
    rules = [
        ("TRAVEL", ["بلیت", "بلیط", "پرواز", "هواپیما", "قطار", "هتل", "اقامت", "ویلا", "اتوبوس", "اتاقک", "علی بابا", "جاباما"]),
        ("FOOD", ["رستوران", "غذا", "فست فود", "پیتزا", "ساندویچ", "کافه", "اسنپ فود", "سالم و رژیمی"]),
        ("SUPERMARKET", ["سوپرمارکت", "اکسپرس", "نان ", "میوه", "سبزی", "خواربار", "افق کوروش", "اکالا", "دیجی جت", "اسنپ مارکت"]),
        ("RIDE", ["سفر", "تاکسی", "وانت", "موتور", "پیک", "اسنپ باکس", "جابه‌جایی", "جابه جایی"]),
        ("TELECOM", ["اینترنت", "بسته", "مودم", "5g", "مکالمه", "همراه اول", "ایرانسل", "رایتل"]),
        ("ENTERTAINMENT", ["فیلم", "سریال", "اشتراک", "سینما", "کتاب", "فیلیمو", "نماوا", "فیدیبو", "طاقچه"]),
        ("FINTECH", ["اقساط", "اقساطی", "وام", "طلای دیجیتال", "بیمه", "دیجی پی", "اسنپ پی", "ترب پی", "کش بک"]),
        ("SHOPPING", ["فروشگاه", "خرید", "سبد", "پوشاک", "لباس", "کفش", "موبایل", "گوشی", "لپ تاپ", "ویتامین", "مکمل", "پرفروش", "تپسی شاپ", "باسلام", "بانی مد", "تکنولایف", "دیجی کالا"]),
    ]
    best, bh = "GENERAL", 0
    for cat, kws in rules:
        h = sum(1 for k in kws if k in n)
        if h > bh:
            bh, best = h, cat
    return best


def train_multinomial_lr(examples, labels, dim=FEATURE_DIM, epochs=22, lr=0.45, l2=1e-4, seed=42):
    rng = random.Random(seed)
    num_c = len(labels)
    lbl_to_idx = {l: i for i, l in enumerate(labels)}
    W = np.zeros((num_c, dim), dtype=np.float32)
    b = np.zeros(num_c, dtype=np.float32)

    # Pre-featurize
    data = [(extract_features(txt, dim), lbl_to_idx[lbl]) for txt, lbl in examples if lbl in lbl_to_idx]
    # Inverse-frequency class weighting to handle imbalanced SMS data cleanly
    counts = Counter(y for _, y in data)
    total = len(data)
    class_w = {c: min(4.0, total / (num_c * max(1, counts[c]))) for c in range(num_c)}

    for ep in range(epochs):
        rng.shuffle(data)
        cur_lr = lr / (1.0 + 0.08 * ep)
        for feats, y in data:
            if not feats:
                continue
            idxs = np.fromiter(feats.keys(), dtype=np.int32)
            vals = np.fromiter(feats.values(), dtype=np.float32)
            logits = W[:, idxs] @ vals + b
            logits -= logits.max()
            exp_l = np.exp(logits)
            probs = exp_l / exp_l.sum()
            probs[y] -= 1.0
            scale = cur_lr * class_w[y]
            W[:, idxs] -= scale * np.outer(probs, vals) + (cur_lr * l2) * W[:, idxs]
            b -= scale * probs

    return W, b


def predict_one(W, b, text, labels, dim=FEATURE_DIM):
    feats = extract_features(text, dim)
    if not feats:
        return labels[0], 1.0 / len(labels)
    idxs = np.fromiter(feats.keys(), dtype=np.int32)
    vals = np.fromiter(feats.values(), dtype=np.float32)
    logits = W[:, idxs] @ vals + b
    logits -= logits.max()
    probs = np.exp(logits)
    probs /= probs.sum()
    best = int(np.argmax(probs))
    return labels[best], float(probs[best])


def quantize_int8_per_class(W: np.ndarray):
    scales = np.zeros(W.shape[0], dtype=np.float32)
    Wq = np.zeros_like(W, dtype=np.int8)
    for c in range(W.shape[0]):
        max_abs = float(np.max(np.abs(W[c])))
        s = (max_abs / 127.0) if max_abs > 1e-12 else 1.0
        scales[c] = s
        Wq[c] = np.clip(np.round(W[c] / s), -127, 127).astype(np.int8)
    return Wq, scales


def evaluate(W, b, eval_pairs, labels):
    correct = 0
    per_c = Counter()
    per_c_ok = Counter()
    for txt, exp in eval_pairs:
        pred, _ = predict_one(W, b, txt, labels)
        per_c[exp] += 1
        if pred == exp:
            correct += 1
            per_c_ok[exp] += 1
    acc = correct / max(1, len(eval_pairs))
    detail = {c: round(per_c_ok[c] / max(1, per_c[c]), 3) for c in sorted(per_c.keys())}
    return acc, detail


def write_binary_model(out_path: str, tasks: list):
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "wb") as f:
        f.write(b"PMSM")
        f.write(struct.pack("<I", 1))            # version
        f.write(struct.pack("<I", FEATURE_DIM))  # feature dim
        f.write(struct.pack("<I", len(tasks)))   # task count
        for name, labels, W, b in tasks:
            name_b = name.encode("utf-8")
            f.write(struct.pack("<H", len(name_b)))
            f.write(name_b)
            f.write(struct.pack("<I", len(labels)))
            for lbl in labels:
                lb = lbl.encode("utf-8")
                f.write(struct.pack("<H", len(lb)))
                f.write(lb)
            f.write(b.astype("<f4").tobytes())
            Wq, scales = quantize_int8_per_class(W)
            f.write(scales.astype("<f4").tobytes())
            f.write(Wq.tobytes())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", default="", help="Optional temporary redacted JSONL corpus")
    ap.add_argument("--eval-unseen", default="ml/eval_unseen_persian.json")
    ap.add_argument("--out", default="app/src/main/assets/pms_ai_model.bin")
    ap.add_argument("--metrics", default="ml/metrics.json")
    args = ap.parse_args()

    exp_seeds, cat_seeds = synthetic_seed_examples()
    exp_data = [(t, l) for l, ts in exp_seeds.items() for t in ts] * 4
    cat_data = [(t, l) for l, ts in cat_seeds.items() for t in ts] * 4
    promo_data = [
        ("کد ورود به اسنپ: 12345", "NOT_PROMO"),
        ("رمز دوم پویا برای خرید اینترنتی", "NOT_PROMO"),
        ("برداشت مبلغ ۵۰۰۰۰۰ ریال از حساب مانده", "NOT_PROMO"),
        ("واریز حقوق به حساب شما انجام شد", "NOT_PROMO"),
        ("کد تایید حساب کاربری شما", "NOT_PROMO"),
        ("Your verification code is 482910", "NOT_PROMO"),
        ("سلام خوبی کی میای خونه", "NOT_PROMO"),
        ("بسته ارسالی شما تحویل پیک شد", "NOT_PROMO"),
        ("پرداخت قبض برق با موفقیت انجام شد", "NOT_PROMO"),
        ("قسط شما سررسید شد لطفا پرداخت کنید", "NOT_PROMO"),
    ] * 12

    corpus_count = 0
    if args.corpus and os.path.exists(args.corpus):
        with open(args.corpus, encoding="utf-8") as f:
            for line in f:
                row = json.loads(line)
                txt = row["text"]
                kind = row["kind"]
                corpus_count += 1
                if kind == "promo":
                    promo_data.append((txt, "PROMO"))
                    exp_data.append((txt, weak_label_expiry(txt)))
                    cat_data.append((txt, weak_label_category(txt)))
                elif kind == "non_promo":
                    promo_data.append((txt, "NOT_PROMO"))

    # Add synthetic promo positives
    for txt, _ in exp_data[:60]:
        promo_data.append((txt + " کد تخفیف", "PROMO"))

    print(f"Training samples -> promo={len(promo_data)} expiry={len(exp_data)} category={len(cat_data)} (corpus={corpus_count})")

    # Train/val split (80/20) on held-out corpus slice
    rng = random.Random(42)
    exp_copy = list(exp_data); rng.shuffle(exp_copy)
    cat_copy = list(cat_data); rng.shuffle(cat_copy)
    pr_copy = list(promo_data); rng.shuffle(pr_copy)

    es = int(len(exp_copy) * 0.85)
    cs = int(len(cat_copy) * 0.85)
    ps = int(len(pr_copy) * 0.85)

    Wp, bp = train_multinomial_lr(pr_copy[:ps], PROMO_LABELS, epochs=18, lr=0.45)
    We, be = train_multinomial_lr(exp_copy[:es], EXPIRY_LABELS, epochs=24, lr=0.55)
    Wc, bc = train_multinomial_lr(cat_copy[:cs], CATEGORY_LABELS, epochs=24, lr=0.50)

    pr_val_acc, pr_val_detail = evaluate(Wp, bp, pr_copy[ps:], PROMO_LABELS)
    exp_val_acc, exp_val_detail = evaluate(We, be, exp_copy[es:], EXPIRY_LABELS)
    cat_val_acc, cat_val_detail = evaluate(Wc, bc, cat_copy[cs:], CATEGORY_LABELS)

    # Evaluate on 100%-unseen challenge Persian slang set!
    unseen = json.load(open(args.eval_unseen, encoding="utf-8"))
    unseen_exp_pairs = [(x["text"], x["expected_expiry"]) for x in unseen]
    unseen_cat_pairs = [(x["text"], x["expected_category"]) for x in unseen]

    # Check FP32 vs INT8 accuracy drop!
    We_q, Se = quantize_int8_per_class(We)
    We_deq = We_q.astype(np.float32) * Se[:, None]
    Wc_q, Sc = quantize_int8_per_class(Wc)
    Wc_deq = Wc_q.astype(np.float32) * Sc[:, None]

    unseen_exp_acc_fp, unseen_exp_detail = evaluate(We, be, unseen_exp_pairs, EXPIRY_LABELS)
    unseen_exp_acc_q, _ = evaluate(We_deq, be, unseen_exp_pairs, EXPIRY_LABELS)
    unseen_cat_acc_fp, unseen_cat_detail = evaluate(Wc, bc, unseen_cat_pairs, CATEGORY_LABELS)
    unseen_cat_acc_q, _ = evaluate(Wc_deq, bc, unseen_cat_pairs, CATEGORY_LABELS)

    # Retrain on 100% of data for final exported binary
    Wp_f, bp_f = train_multinomial_lr(promo_data, PROMO_LABELS, epochs=18, lr=0.45)
    We_f, be_f = train_multinomial_lr(exp_data, EXPIRY_LABELS, epochs=24, lr=0.55)
    Wc_f, bc_f = train_multinomial_lr(cat_data, CATEGORY_LABELS, epochs=24, lr=0.50)

    write_binary_model(args.out, [
        ("is_promo", PROMO_LABELS, Wp_f, bp_f),
        ("expiry_intent", EXPIRY_LABELS, We_f, be_f),
        ("category", CATEGORY_LABELS, Wc_f, bc_f),
    ])
    size_kb = os.path.getsize(args.out) / 1024.0

    metrics = {
        "feature_dim": FEATURE_DIM,
        "quantization": "INT8_per_class_symmetric",
        "model_size_kb": round(size_kb, 1),
        "corpus_rows_used": corpus_count,
        "val_promo_acc": round(pr_val_acc, 4),
        "val_expiry_acc": round(exp_val_acc, 4),
        "val_category_acc": round(cat_val_acc, 4),
        "unseen_expiry_acc_fp32": round(unseen_exp_acc_fp, 4),
        "unseen_expiry_acc_int8": round(unseen_exp_acc_q, 4),
        "unseen_expiry_per_class": unseen_exp_detail,
        "unseen_category_acc_fp32": round(unseen_cat_acc_fp, 4),
        "unseen_category_acc_int8": round(unseen_cat_acc_q, 4),
        "unseen_category_per_class": unseen_cat_detail,
    }
    os.makedirs(os.path.dirname(args.metrics), exist_ok=True)
    with open(args.metrics, "w", encoding="utf-8") as f:
        json.dump(metrics, f, ensure_ascii=False, indent=2)

    print(json.dumps(metrics, ensure_ascii=False, indent=2))
    print(f"Exported quantized model -> {args.out} ({size_kb:.1f} KB)")


if __name__ == "__main__":
    main()
