import numpy as np
import pandas as pd


BASE_FEATURES = [
    "amount",
    "source_balance",
    "target_balance",
]

FEATURE_COLUMNS = BASE_FEATURES + [
    "relative_amount",
]


def build_features(frame: pd.DataFrame) -> pd.DataFrame:

    features = frame[BASE_FEATURES].astype("float64").copy()

    if not np.isfinite(features.to_numpy()).all():
        raise ValueError("Non-finite feature values encountered")

    invalid = (
        (features["amount"] <= 0)
        | (features["source_balance"] < 0)
        | (features["target_balance"] < 0)
    )

    if invalid.any():
        raise ValueError("Invalid financial feature values")

    features["relative_amount"] = (
        features["amount"]
        / (features["amount"] + features["source_balance"])
    )

    return features[FEATURE_COLUMNS]