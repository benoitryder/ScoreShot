"""
Pump It Up (unfinished, unknown state)

Expected data/ files, not provided in the repository
- pump.png -- reference screenshot of Pump It Up result screen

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


def build_assets(output_dir: Path, force: bool) -> None:
    build_features_file(output_dir, "pump.png", scale=0.5, force=force)


register_game(
    Game(
        id = "pump",
        full_name = "Pump It Up",
        short_name = "PIU",
        details = ["perfect", "great", "good", "bad", "miss", "combo"],
        props = {
            "stage":   GameProp("Song",    format="str"),
            "title":   GameProp("Title",   format="str"),
            "level":   GameProp("Level",   ),
            "score":   GameProp("Score",   ),
            "perfect": GameProp("Perfect", ),
            "great":   GameProp("Great",   ),
            "good":    GameProp("Good",    ),
            "bad":     GameProp("Bad",     ),
            "miss":    GameProp("Miss",    ),
            "combo":   GameProp("Combo",   ),
        },
        asset_builder = build_assets,
    ),
    [
        GameScreen(
            id = "pump_phoenix",
            name = "PIU (Phoenix)",
            features_id = "pump",
            player_count = 2,
            props = {},
            elements = [
                FormattedValueElement("stage", "${song_name} (${level})"),
                TextRecognitionElement("title",   pos=[(0.500, 0.187)], margin=(0.140, 0.050)),
                TextRecognitionElement("level",   pos=[(0.341, 0.332), (0.659, 0.332)], margin=(0.035, 0.030)),
                TextRecognitionElement("score",   pos=[(0.185, 0.370), (0.815, 0.370)], margin=(0.100, 0.022)),
                TextRecognitionElement("perfect", pos=[(0.330, 0.429), (0.670, 0.429)], margin=(0.020, 0.012)),
                TextRecognitionElement("great",   pos=[(0.330, 0.472), (0.670, 0.472)], margin=(0.020, 0.012)),
                TextRecognitionElement("good",    pos=[(0.330, 0.515), (0.670, 0.515)], margin=(0.020, 0.012)),
                TextRecognitionElement("bad",     pos=[(0.330, 0.558), (0.670, 0.558)], margin=(0.020, 0.012)),
                TextRecognitionElement("miss",    pos=[(0.330, 0.601), (0.670, 0.601)], margin=(0.020, 0.012)),
                TextRecognitionElement("combo",   pos=[(0.330, 0.644), (0.670, 0.644)], margin=(0.020, 0.012)),
            ],
        ),
    ],
    [],
)

