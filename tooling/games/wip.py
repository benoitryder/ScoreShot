"""
Games unfinished or not working
"""
from pathlib import Path

from . import (
    FormattedValueElement,
    Game,
    GameProp,
    GameScreen,
    TextRecognitionElement,
    build_features_file,
    register_game,
)


def build_popn_assets(output_dir: Path, force: bool) -> None:
    build_features_file(output_dir, "popn.png", scale=0.5, force=force)


register_game(
    Game(
        id = "popn",
        full_name = "Pop'n Music",
        short_name = "PopN",
        details = ["cool", "great", "good", "bad", "combo"],
        props = {
            "stage":      GameProp("Song",       format="str"),
            "title":      GameProp("Title",      format="str"),
            "score":      GameProp("Score",      ),
            "difficulty": GameProp("Difficulty", ),
            "level":      GameProp("Level",      ),
            "cool":       GameProp("Cool",       ),
            "great":      GameProp("Great",      ),
            "good":       GameProp("Good",       ),
            "bad":        GameProp("Bad",        ),
            "combo":      GameProp("Combo",      ),
        },
        asset_builder = build_popn_assets,
    ),
    [
        GameScreen(
            id = "popn",
            name = "Pop'n Music",
            features_id = "popn",
            player_count = 1,
            props = {},
            elements = [
                FormattedValueElement("stage", "${title} (${level})"),
                TextRecognitionElement("title",      pos=[(0.500, 0.367)], margin=(0.120, 0.050)),
                TextRecognitionElement("score",      pos=[(0.570, 0.576)], margin=(0.060, 0.032)),
                TextRecognitionElement("difficulty", pos=[(0.565, 0.275)], margin=(0.040, 0.032),
                                       choices={"Easy": "easy", "Normal": "normal", "Hyper": "hyper", "EX": "ex"}),
                TextRecognitionElement("level",      pos=[(0.630, 0.275)], margin=(0.020, 0.032)),
                TextRecognitionElement("cool",       pos=[(0.600, 0.648)], margin=(0.030, 0.020)),
                TextRecognitionElement("great",      pos=[(0.600, 0.683)], margin=(0.030, 0.020)),
                TextRecognitionElement("good",       pos=[(0.600, 0.718)], margin=(0.030, 0.020)),
                TextRecognitionElement("bad",        pos=[(0.600, 0.753)], margin=(0.030, 0.020)),
                TextRecognitionElement("combo",      pos=[(0.600, 0.810)], margin=(0.030, 0.020)),
            ],
        ),
    ],
    [],
)

