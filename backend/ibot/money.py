"""IBOT Coin monetary constants and exact integer unit handling.

All accounting is done in integer atomic units. One IBT is 100,000,000 units
(8 decimal places). Python floats are rejected everywhere: they cannot
represent decimal money exactly and must never touch the ledger.
"""

from __future__ import annotations

import re

NAME = "IBOT Coin"
SYMBOL = "IBT"
DECIMALS = 8
UNITS_PER_IBT = 10 ** DECIMALS

MAX_SUPPLY_IBT = 21_000_000
MAX_SUPPLY_UNITS = MAX_SUPPLY_IBT * UNITS_PER_IBT

# Whole part limited to 15 digits so oversized strings fail cleanly before the
# cap check; the cap check itself is the authoritative limit.
_AMOUNT_RE = re.compile(r"^(?:0|[1-9]\d{0,14})(?:\.\d{1,8})?$")


class MoneyError(ValueError):
    pass


def parse_ibt(value: str) -> int:
    """Parse a human IBT amount string into integer atomic units.

    Accepts only plain decimal strings such as "12", "0.5", "1.23456789".
    Rejects floats, ints, signs, separators, exponents and >8 decimal places.
    """
    if type(value) is not str:
        raise MoneyError("IBT amounts must be decimal strings, never numbers or floats")
    text = value
    if not _AMOUNT_RE.match(text):
        raise MoneyError(
            "invalid IBT amount: expected a non-negative decimal string with at most 8 decimal places"
        )
    whole, _, frac = text.partition(".")
    units = int(whole) * UNITS_PER_IBT + int((frac + "0" * DECIMALS)[:DECIMALS])
    if units > MAX_SUPPLY_UNITS:
        raise MoneyError(f"amount exceeds the maximum supply of {MAX_SUPPLY_IBT} IBT")
    return units


def validate_units(units: int, *, allow_zero: bool = False) -> int:
    """Validate an integer atomic-unit amount."""
    if type(units) is not int:
        raise MoneyError("amount_units must be an integer")
    if units < 0 or (units == 0 and not allow_zero):
        raise MoneyError("amount_units must be positive")
    if units > MAX_SUPPLY_UNITS:
        raise MoneyError("amount_units exceeds the maximum supply")
    return units


def format_ibt(units: int, *, trim: bool = False) -> str:
    """Format integer atomic units as an exact decimal IBT string."""
    if type(units) is not int:
        raise MoneyError("units must be an integer")
    sign = "-" if units < 0 else ""
    whole, frac = divmod(abs(units), UNITS_PER_IBT)
    frac_text = f"{frac:0{DECIMALS}d}"
    if trim:
        frac_text = frac_text.rstrip("0")
    if not frac_text:
        return f"{sign}{whole}"
    return f"{sign}{whole}.{frac_text}"
