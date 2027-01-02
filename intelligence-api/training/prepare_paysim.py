import hashlib
import json
from pathlib import Path

import numpy as np
import pandas as pd

from app.risk.features import build_features, FEATURE_COLUMNS


ROOT = Path(__file__).resolve().parents[1]

RAW_PATH = ROOT / "data" / "raw" / "paysim.csv"
OUTPUT_DIR = ROOT / "data" / "processed"
REPORT_PATH = ROOT / "reports" / "paysim_summary.json"
DAILY_REPORT_PATH = (
    ROOT / "reports" / "paysim_daily_distribution.csv"
)

RAW_COLUMNS = [
    "step",
    "type",
    "amount",
    "oldbalanceOrg",
    "oldbalanceDest",
    "isFraud",
]

CHUNK_SIZE = 500_000


def load_valid_transfers():

    chunks = []

    counts = {
        "raw_rows": 0,
        "raw_frauds": 0,
        "transfer_rows": 0,
        "transfer_frauds": 0,
    }

    reader = pd.read_csv(
        RAW_PATH,
        usecols=RAW_COLUMNS,
        chunksize=CHUNK_SIZE,
    )

    for chunk in reader:

        if not chunk["isFraud"].isin([0, 1]).all():
            raise ValueError("Unexpected fraud labels")

        counts["raw_rows"] += len(chunk)
        counts["raw_frauds"] += int(chunk["isFraud"].sum())

        transfers = chunk.loc[
            chunk["type"] == "TRANSFER"
        ].copy()

        counts["transfer_rows"] += len(transfers)
        counts["transfer_frauds"] += int(
            transfers["isFraud"].sum()
        )

        numeric_columns = [
            "amount",
            "oldbalanceOrg",
            "oldbalanceDest",
        ]

        finite = np.isfinite(
            transfers[numeric_columns].to_numpy()
        ).all(axis=1)

        valid = transfers.loc[
            finite
            & (transfers["step"] > 0)
            & (transfers["amount"] > 0)
            & (transfers["oldbalanceOrg"] >= 0)
            & (transfers["oldbalanceDest"] >= 0)
        ].copy()

        valid = valid.rename(
            columns={
                "oldbalanceOrg": "source_balance",
                "oldbalanceDest": "target_balance",
            }
        )

        # Identify executable transfers without removing
        # insufficiently funded requests.
        valid["eligible_for_execution"] = (
            valid["amount"] <= valid["source_balance"]
        )

        columns = [
            "step",
            "amount",
            "source_balance",
            "target_balance",
            "eligible_for_execution",
            "isFraud",
        ]

        chunks.append(valid[columns])

    dataset = pd.concat(chunks, ignore_index=True)

    if dataset.empty:
        raise ValueError("No valid transfers found")

    dataset = dataset.sort_values(
        "step",
        kind="stable"
    ).reset_index(drop=True)

    eligible = dataset.loc[
        dataset["eligible_for_execution"]
    ]

    counts["valid_rows"] = len(dataset)
    counts["valid_frauds"] = int(dataset["isFraud"].sum())

    counts["eligible_rows"] = len(eligible)
    counts["eligible_frauds"] = int(eligible["isFraud"].sum())

    counts["ineligible_rows"] = len(dataset) - len(eligible)

    counts["ineligible_frauds"] = (
        counts["valid_frauds"]
        - counts["eligible_frauds"]
    )

    return dataset, counts


def chronological_split(dataset):

    cumulative_counts = (
        dataset.groupby("step")
        .size()
        .sort_index()
        .cumsum()
    )

    train_index = cumulative_counts.searchsorted(
        len(dataset) * 0.70
    )

    validation_index = cumulative_counts.searchsorted(
        len(dataset) * 0.85
    )

    train_end = int(cumulative_counts.index[train_index])
    validation_end = int(
        cumulative_counts.index[validation_index]
    )

    splits = {
        "train": dataset.loc[
            dataset["step"] <= train_end
        ].copy(),

        "validation": dataset.loc[
            (dataset["step"] > train_end)
            & (dataset["step"] <= validation_end)
        ].copy(),

        "test": dataset.loc[
            dataset["step"] > validation_end
        ].copy(),
    }

    return splits, train_end, validation_end


def summarize_population(frame):

    frauds = int(frame["isFraud"].sum())
    rows = len(frame)

    return {
        "rows": rows,
        "frauds": frauds,
        "legitimate": rows - frauds,
        "fraud_percentage": round(100 * frauds / rows, 4),
        "first_step": int(frame["step"].min()),
        "last_step": int(frame["step"].max()),
    }


def summarize_split(frame):

    eligible = frame.loc[
        frame["eligible_for_execution"]
    ]

    return {
        "all_transfers": summarize_population(frame),
        "eligible_transfers": summarize_population(eligible),
    }


def create_daily_report(dataset):

    daily_data = dataset.assign(
        day=(dataset["step"] - 1) // 24 + 1,
        eligible_fraud=(
            dataset["isFraud"]
            * dataset["eligible_for_execution"]
        ),
    )

    daily = (
        daily_data.groupby("day")
        .agg(
            rows=("isFraud", "size"),
            frauds=("isFraud", "sum"),
            eligible_rows=("eligible_for_execution", "sum"),
            eligible_frauds=("eligible_fraud", "sum"),
        )
        .reset_index()
    )

    daily["fraud_percentage"] = (
        100 * daily["frauds"] / daily["rows"]
    )

    daily["eligible_fraud_percentage"] = (
        100 * daily["eligible_frauds"]
        / daily["eligible_rows"].replace(0, np.nan)
    )

    return daily


def summarize_near_balance_draining(dataset):

    eligible = dataset.loc[
        dataset["eligible_for_execution"]
    ].copy()

    # Transfers requesting at least 99% of the source balance.
    eligible["near_balance_drain"] = (
        eligible["amount"]
        >= 0.99 * eligible["source_balance"]
    )

    rates = (
        eligible.groupby("isFraud")["near_balance_drain"]
        .mean()
        * 100
    )

    return {
        "legitimate_percentage": round(float(rates.loc[0]), 4),
        "fraudulent_percentage": round(float(rates.loc[1]), 4),
    }


def main():

    dataset, counts = load_valid_transfers()

    engineered_features = build_features(dataset)

    prepared = pd.concat(
        [
            dataset[["step"]],
            engineered_features,
            dataset[["eligible_for_execution", "isFraud"]],
        ],
        axis=1,
    )

    splits, train_end, validation_end = chronological_split(
        prepared
    )

    for name, split in splits.items():

        eligible = split.loc[
            split["eligible_for_execution"]
        ]

        if split.empty or split["isFraud"].nunique() != 2:
            raise ValueError(
                f"{name}: all-transfer population "
                "must contain both classes"
            )

        if eligible.empty or eligible["isFraud"].nunique() != 2:
            raise ValueError(
                f"{name}: eligible population "
                "must contain both classes"
            )

    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    REPORT_PATH.parent.mkdir(parents=True, exist_ok=True)

    for name, split in splits.items():

        split.to_csv(
            OUTPUT_DIR / f"{name}.csv",
            index=False,
        )

    daily = create_daily_report(dataset)
    daily.to_csv(DAILY_REPORT_PATH, index=False)

    with RAW_PATH.open("rb") as file:
        dataset_hash = hashlib.file_digest(
            file, "sha256"
        ).hexdigest()

    report = {
        "source": "https://www.kaggle.com/datasets/ealaxi/paysim1",
        "dataset_sha256": dataset_hash,
        "filtering": counts,
        "features": FEATURE_COLUMNS,
        "train_end_step": train_end,
        "validation_end_step": validation_end,
        "near_balance_draining": (
            summarize_near_balance_draining(dataset)
        ),
        "splits": {
            name: summarize_split(split)
            for name, split in splits.items()
        },
    }

    REPORT_PATH.write_text(
        json.dumps(report, indent=2) + "\n"
    )

    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()