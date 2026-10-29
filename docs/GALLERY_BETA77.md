# Beta 77 - Gallery status spacing and edge gestures

The Gallery title and transfer indicators now occupy separate grid rows, avoiding absolute-position overlap without moving the header rail. Landscape outward pulls return to shooting at either scroll boundary; swipes within the gallery still scroll normally. The edge tolerance permits minor scroll rounding and overscroll.

Verification: application regression suite, signed Android build, and AWS release verification. Physical phone layout and touch behavior remain unchecked.
