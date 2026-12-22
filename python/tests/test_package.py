import upgrade_agent


def test_package_is_importable() -> None:
    assert upgrade_agent.__name__ == "upgrade_agent"
