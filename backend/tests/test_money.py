import pytest

from ibot.money import (
    MAX_SUPPLY_IBT,
    MAX_SUPPLY_UNITS,
    MoneyError,
    format_ibt,
    parse_ibt,
    validate_units,
)


def test_supply_constants():
    assert MAX_SUPPLY_IBT == 21_000_000
    assert MAX_SUPPLY_UNITS == 2_100_000_000_000_000
    assert MAX_SUPPLY_UNITS < 2 ** 63 - 1  # fits signed 64-bit integers


@pytest.mark.parametrize(
    "text,expected",
    [
        ("0", 0),
        ("1", 100_000_000),
        ("0.00000001", 1),
        ("0.5", 50_000_000),
        ("125.5", 12_550_000_000),
        ("21000000", MAX_SUPPLY_UNITS),
        ("21000000.00000000", MAX_SUPPLY_UNITS),
        ("0.00000000", 0),
    ],
)
def test_parse_ibt(text, expected):
    assert parse_ibt(text) == expected


@pytest.mark.parametrize(
    "bad",
    [
        "",
        " ",
        "-1",
        "+1",
        "1,000",
        "1e3",
        "1.123456789",  # 9 decimal places
        "21000000.00000001",  # above cap
        "1000000000000000",  # above cap / too many digits
        ".5",
        "1.",
        "1 ",
        "abc",
        "NaN",
    ],
)
def test_parse_ibt_rejects_invalid_strings(bad):
    with pytest.raises(MoneyError):
        parse_ibt(bad)


@pytest.mark.parametrize("bad", [1.5, 1, True, None, b"1"])
def test_parse_ibt_rejects_non_strings(bad):
    with pytest.raises(MoneyError):
        parse_ibt(bad)


def test_format_roundtrip():
    expected = {
        "0": "0.00000000",
        "0.00000001": "0.00000001",
        "0.5": "0.50000000",
        "1.23456789": "1.23456789",
        "21000000": "21000000.00000000",
    }
    for text, formatted in expected.items():
        units = parse_ibt(text)
        assert format_ibt(units) == formatted
        assert parse_ibt(format_ibt(units)) == units
        assert parse_ibt(format_ibt(units, trim=True)) == units


def test_format_trim_and_negative():
    assert format_ibt(parse_ibt("1.50000000"), trim=True) == "1.5"
    assert format_ibt(parse_ibt("2.00000000"), trim=True) == "2"
    assert format_ibt(-1) == "-0.00000001"
    assert format_ibt(-100_000_000, trim=True) == "-1"


def test_validate_units():
    assert validate_units(1) == 1
    assert validate_units(0, allow_zero=True) == 0
    for bad in (0, -1, 1.0, "1", True, None, MAX_SUPPLY_UNITS + 1):
        with pytest.raises(MoneyError):
            validate_units(bad)
    with pytest.raises(MoneyError):
        format_ibt(1.5)
