"""Summarize field-level results without loading any private images or profiles."""
from collections import Counter, defaultdict
import csv
from pathlib import Path
from statistics import median

ROOT = Path(__file__).resolve().parent


def groups(table, keys, metrics):
    """Reject duplicate rows, missing fields, negative or fractional measurements."""
    seen, rows = set(), defaultdict(list)
    with (ROOT / (table + ".csv")).open(encoding="utf-8", newline="") as fp:
        for row in csv.DictReader(fp):
            group = tuple(row[k] for k in keys)
            sample = row["field"]
            if not sample or not all(group) or (group, sample) in seen:
                raise ValueError((table, group, sample))
            seen.add((group, sample))
            if not all(row[m].isdigit() for m in metrics):
                raise ValueError((table, sample))
            rows[group].append((sample, Counter({k: int(row[k]) for k in metrics})))
    for group, values in sorted(rows.items()):
        yield " / ".join(group), values, sum((v for _, v in values), Counter())


def fraction(n, d):
    return f"{n}/{d}" if d else "n/a"


def f1(m):
    return 2 * m["tp"] / (m["gt"] + m["pred"])


def main():
    print("Instances • per-object F1, median field F1 and weakest field")
    keys = "gt pred tp nweak weak nrough rough glued split".split()
    for tag, rows, t in groups("instances", ["cohort", "method"], keys):
        scores = []
        for field, m in rows:
            if m["tp"] > min(m["gt"], m["pred"]) or m["weak"] > min(m["tp"], m["nweak"]) or m["rough"] > min(m["tp"], m["nrough"]):
                raise ValueError((tag, field))
            scores.append((f1(m), field))
        low, name = min(scores)
        print(f"{tag}  n={len(rows)}  TP={t['tp']}  GT={t['gt']}  predictions={t['pred']}"
              f"  F1={f1(t):.4f}  median={median(p[0] for p in scores):.4f}"
              f"  lowest={low:.4f} ({name})  weak={fraction(t['weak'], t['nweak'])}"
              f"  irregular={fraction(t['rough'], t['nrough'])}  joined={t['glued']}  split={t['split']}")

    print("\nReference-derived clicks • no draft counts as a miss for real targets")
    keys = "trials drafts matched weak_ref weak rough_ref rough".split()
    for tag, rows, t in groups("point", ["cohort", "method", "click"], keys):
        for field, m in rows:
            if not m["matched"] <= m["drafts"] <= m["trials"]:
                raise ValueError((tag, field))
        print(f"{tag}  trials={t['trials']}  drafts={t['drafts']}  matched={t['matched']}"
              f"  weak={fraction(t['weak'], t['weak_ref'])}  irregular={fraction(t['rough'], t['rough_ref'])}")

    print("\nBlots • position coverage only, no expert band truth")
    keys = "clear_ref weak_ref blank_ref unscored boxes clear weak blank clues blocked changed added".split()
    for tag, rows, t in groups("blot", ["cohort", "stage"], keys):
        for field, m in rows:
            if m["clues"] != m["blocked"] + m["changed"] + m["added"]:
                raise ValueError((tag, field))
            if any(m[k] > m[k + "_ref"] for k in ("clear", "weak", "blank")):
                raise ValueError((tag, field))
        print(f"{tag}  n={len(rows)}  boxes={t['boxes']}  clear={fraction(t['clear'], t['clear_ref'])}"
              f"  weak={fraction(t['weak'], t['weak_ref'])}  blank={fraction(t['blank'], t['blank_ref'])}"
              f"  unscored={t['unscored']}  clues={t['clues']}  blocked={t['blocked']}"
              f"  changed={t['changed']}  added={t['added']}")


if __name__ == "__main__":
    main()
