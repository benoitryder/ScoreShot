"""
Pump It Up (unfinished, unknown state)

Expected data/ files, not provided in the repository
- pump.png -- reference screenshot of Pump It Up result screen

"""
from pathlib import Path

from . import (
    ComputedValueElement,
    ConstantValueElement,
    FieldElement,
    FormattedValueElement,
    Game,
    GameProp,
    GameScreen,
    SteppedValueElement,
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
            "mode":    GameProp("Mode",    format="str"),
            "level":   GameProp("Level",   ),
            "score":   GameProp("Score",   ),
            "failed":  GameProp("Failed",  format="bool"),
            "grade":   GameProp("Grade",   format="str"),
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
                #TODO Detect those values
                ConstantValueElement("mode", "S"),
                ConstantValueElement("failed", False),
                # Recognized text
                TextRecognitionElement("title",   pos=[(0.500, 0.187)], margin=(0.140, 0.050)),
                #TODO Use a better method to recognize level
                TextRecognitionElement("level",   pos=[(0.341, 0.332), (0.659, 0.332)], margin=(0.035, 0.030)),
                TextRecognitionElement("score",   pos=[(0.185, 0.370), (0.815, 0.370)], margin=(0.100, 0.022)),
                TextRecognitionElement("perfect", pos=[(0.330, 0.429), (0.670, 0.429)], margin=(0.020, 0.012)),
                TextRecognitionElement("great",   pos=[(0.330, 0.472), (0.670, 0.472)], margin=(0.020, 0.012)),
                TextRecognitionElement("good",    pos=[(0.330, 0.515), (0.670, 0.515)], margin=(0.020, 0.012)),
                TextRecognitionElement("bad",     pos=[(0.330, 0.558), (0.670, 0.558)], margin=(0.020, 0.012)),
                TextRecognitionElement("miss",    pos=[(0.330, 0.601), (0.670, 0.601)], margin=(0.020, 0.012)),
                TextRecognitionElement("combo",   pos=[(0.330, 0.644), (0.670, 0.644)], margin=(0.020, 0.012)),
                # User inputs
                FieldElement("title"),
                FieldElement("mode", choices={"S": "Single", "D": "Double", "C": "Co-Op"}),
                FieldElement("level"),
                FieldElement("score"),
                FieldElement("perfect"),
                FieldElement("great"),
                FieldElement("good"),
                FieldElement("bad"),
                FieldElement("miss"),
                FieldElement("combo"),
                FieldElement("failed"),
                # Derived values
                SteppedValueElement("grade", "score", {
                    995000: "SSS+",
                    990000: "SSS",
                    985000: "SS+",
                    980000: "SS",
                    975000: "S+",
                    970000: "S",
                    960000: "AAA+",
                    950000: "AAA",
                    925000: "AA+",
                    900000: "AA",
                    800000: "A+",
                    750000: "A",
                    700000: "B",
                    600000: "C",
                    450000: "D",
                    0: "F",
                }),
                #TODO Use a database of all songs an use an ID in stage
                FormattedValueElement("stage", "${mode}.${level}.${title}"),
                ComputedValueElement("stage_display", """`[${V.mode ?? '?'}${V.level ?? '?'}] ${V.title ?? '???'}`"""),
            ],
            messages_code = """
                const items = []
                const notes = V.perfect + V.great + V.good + V.bad + V.miss
                const expected = Math.floor((995000 * (V.perfect + 0.6 * V.great + 0.2 * V.good + 0.1 * V.bad) + 5000 * V.combo) / notes)
                if (V.score != expected) {
                    items.push({key: "score", message: `Score does not match judgements (expect ${expected})`})
                }
                if (V.combo > V.perfect + V.great) {
                    items.push({key: "combo", message: `Combo is larger than perfect + great`})
                }
                JSON.stringify(items)
            """,
        ),
    ],
    [],
)

