"""Prints FSRS reference values from py-fsrs (pip install fsrs==6.3.4) for FsrsTest.

Settings match Recall: no learning or relearning steps, no fuzzing, retention 0.9.
Each history is a list of (days after the previous review, rating 1-4).
"""
from datetime import datetime, timedelta, timezone
from fsrs import Scheduler, Card, Rating

HISTORIES = [
    [(0, 3), (3, 3), (8, 3), (20, 3)],
    [(0, 1), (1, 3), (3, 2), (5, 4)],
    [(0, 3), (4, 1), (1, 3), (2, 3), (7, 3)],
    [(0, 4), (15, 3), (40, 1), (0, 3)],
    [(0, 2), (2, 2), (5, 3), (0, 3), (12, 1)],
]

s = Scheduler(learning_steps=(), relearning_steps=(), enable_fuzzing=False, desired_retention=0.9)
start = datetime(2026, 1, 1, 12, tzinfo=timezone.utc)
for h in HISTORIES:
    card = Card()
    t = start
    out = []
    for gap, r in h:
        t = t + timedelta(days=gap)
        card, _ = s.review_card(card, Rating(r), review_datetime=t)
        ivl = (card.due - t).days
        out.append(f"{{{gap}, {r}, {card.stability!r}, {card.difficulty!r}, {ivl}}}")
    print("{" + ", ".join(out) + "},")
