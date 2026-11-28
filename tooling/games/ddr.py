"""
Dance Dance Revolution

Expected data/ files, not provided in the repository
- ddr/ddr_a.ref.jpg -- reference screenshot of DDR A result screen, no special constraints
- ddr/ddr_a20.ref.jpg -- reference screenshot of DDR A20 result screen, no special constraints
- ddr/ddr_a_grade_e.png -- sprite of the "E" grade letter (with transparency) from DDR A
- ddr/ddr_a20_grade_e.png -- sprite of the "E" grade letter (with transparency) from DDR A20
- ddr/songs-ddr.json ddr/charts-ddr-sp.json ddr/charts-ddr-dp.json -- files from `https://github.com/zkldi/Tachi/blob/main/db/seeds/`
- ddr/jackets/<song_id>.jpg -- jacket image of songs

Resolution of jacket images does not matter as they will be shrinked a lot.
Songs without a jacket won't be detected automatically, but they can be selected manually.
"""
import dataclasses
import functools
import json
import sqlite3
from pathlib import Path

from ..images import compute_image_hash, open_cv_image
from . import (
    DATA_DIR,
    ComputedValueElement,
    ConstantValueElement,
    DatabaseImageMatchingElement,
    DatabaseTextSearchElement,
    DatabaseValuesElement,
    FieldElement,
    FormattedValueElement,
    Game,
    GameExporter,
    GameProp,
    GameScreen,
    ImageMatchingElement,
    SteppedValueElement,
    TextBoxElement,
    TextRecognitionElement,
    build_features_file,
    register_game,
)

STYLES = ["SP", "DP"]


DB_INIT_SCRIPT = """
CREATE TABLE songs(
  song_id INTEGER PRIMARY KEY,  -- inGameID
  title TEXT NOT NULL,
  artist TEXT NOT NULL,
  jacket_hash INTEGER
);

CREATE TABLE song_versions(
  song_id INTEGER NOT NULL,
  style TEXT NOT NULL,  -- SP, DP
  version TEXT NOT NULL,
  UNIQUE(song_id, style, version),
  FOREIGN KEY(song_id) REFERENCES songs(_id)
);

CREATE TABLE charts(
  song_id INTEGER NOT NULL,
  style TEXT NOT NULL,  -- SP, DP
  difficulty TEXT NOT NULL,
  level INTEGER NOT NULL,
  steps INTEGER,  -- not available for some charts
  UNIQUE(song_id, style, difficulty),
  FOREIGN KEY(song_id) REFERENCES songs(_id)
)
"""


def jacket_hash(song_id: int) -> int | None:
    path = DATA_DIR / f"ddr/jackets/{song_id}.jpg"
    if path.exists():
        image = open_cv_image(path)
        # Use signed value, for compatibility with sqlite 
        return int.from_bytes(compute_image_hash(image), signed=True)
    else:
        return None

@functools.cache
def load_ddr_json_data(basename: str) -> list[dict]:
    with (DATA_DIR / "ddr" / basename).open() as f:
        return json.load(f)

def song_data() -> list[dict]:
    return load_ddr_json_data("songs-ddr.json")

def charts_data(style: str) -> list[dict]:
    return load_ddr_json_data(f"charts-ddr-{style.lower()}.json")


def build_database(output: Path) -> None:
    """Build the database with DDR information"""

    output.unlink(missing_ok=True)
    db = sqlite3.connect(output)
    db.executescript(DB_INIT_SCRIPT)

    db.executemany(
        "INSERT INTO songs (song_id, title, artist, jacket_hash) VALUES (?, ?, ?, ?)",
        [
            (d["data"]["inGameID"], d["title"], d["artist"], jacket_hash(d["data"]["inGameID"]))
            for d in song_data()
        ]
    )

    db.executemany(
        "INSERT INTO song_versions (song_id, style, version) VALUES (?, ?, ?)",
        # Use a set, because each song has multiple charts
        {
            (d["data"]["inGameID"], style, version)
            for style in STYLES
            for d in charts_data(style)
            for version in d["versions"]
        }
    )

    db.executemany(
        "INSERT INTO charts (song_id, style, difficulty, level, steps) VALUES (?, ?, ?, ?, ?)",
        [
            (d["data"]["inGameID"], style, d["difficulty"], d["levelNum"], d["data"].get("stepCount"))
            for style in STYLES
            for d in charts_data(style)
        ]
    )

    all_versions = {(style, version) for style in STYLES for d in charts_data(style) for version in d["versions"]}
    for style, version in all_versions:
        db.execute(
            f"CREATE VIEW songs_{style.lower()}_{version} AS SELECT song_id, title, artist, jacket_hash, title || ' | ' || artist AS search FROM songs AS s"
            f" WHERE EXISTS(SELECT 1 FROM song_versions WHERE song_id = s.song_id AND style = '{style}' AND version = '{version}')"
        )

    db.commit()
    db.execute("vacuum")

def build_assets(output_dir: Path, force: bool) -> None:
    db_path = output_dir / "ddr.songs.db"
    if force or not db_path.exists():
        print(f"Build DDR database {db_path}")
        #TODO Add a timestamp to the name, to force cache refresh from the app
        build_database(db_path)

    build_features_file(output_dir, "ddr/ddr_a.ref.jpg", scale=0.5, force=force)
    build_features_file(output_dir, "ddr/ddr_a20.ref.jpg", scale=0.5, force=force)


def create_screen(style: str, game_version: str, player_count: int, **kwargs) -> GameScreen:
    version_code = game_version.lower()
    songs_table = f"songs_{style.lower()}_{version_code}"

    difficulties = {s: s for s in ("BEGINNER", "BASIC", "DIFFICULT", "EXPERT", "CHALLENGE")}

    level_dx = {
        "a": 0.158,
        "a20": 0.180,
    }[version_code]

    failed_rect = {
        "a": [(0.177, 0.185, 0.252, 0.340), (0.665, 0.185, 0.740, 0.340)],
        "a20": [(0.158, 0.180, 0.230, 0.342), (0.690, 0.180, 0.762, 0.342)],
    }[version_code]

    #XXX Rework elements to use one element per player slot (don't group)?
    # This will duplicate some data but is more generic probably cleaner
    # Or use a generic condition/filter system?
    elements = [
        # Constants
        ConstantValueElement("style", style),
        ConstantValueElement("game_version", game_version),
        # Song information
        DatabaseImageMatchingElement(
            "ddr.songs.db", songs_table, "song_id",
            result_fields = ["song_id", "title", "artist"],
            image_field = "jacket_hash",
            image_rect = [(0.416, 0.076, 0.584, 0.376)],
        ),
        DatabaseTextSearchElement(
            "ddr.songs.db", songs_table, "song_id",
            result_fields = ["song_id", "title", "artist"],
            text_field = "search",
            text_display = "Song title of artist",
        ),
        ImageMatchingElement(
            "failed",
            values = [ImageMatchingElement.Item(True, f"ddr/ddr_{version_code}_grade_e.png")],
            image_rect = failed_rect,
            max_distance = 8,
            default_value = False,
        ),
        # Recognized text
        TextRecognitionElement("title",      pos=[(0.500, 0.403)], margin=(0.080, 0.023)),
        TextRecognitionElement("artist",     pos=[(0.500, 0.431)], margin=(0.065, 0.015)),
        TextRecognitionElement("difficulty", pos=[(0.5 - level_dx, 0.123), (0.5 + level_dx, 0.123)], margin=(0.030, 0.017), choices=difficulties),
        TextRecognitionElement("level",      pos=[(0.5 - level_dx, 0.166), (0.5 + level_dx, 0.166)], margin=(0.030, 0.024)),
        TextBoxElement("level", rect=[(0.5 - level_dx - 0.015, 0.135, 0.5 - level_dx + 0.2, 0.185), (0.5 + level_dx - 0.02, 0.135, 0.5 + level_dx + 0.015, 0.185)]),  # If text detection failed
        TextRecognitionElement("score",      pos=[(0.280, 0.415), (0.750, 0.415)], margin=(0.100, 0.040)),
        TextRecognitionElement("combo",      pos=[(0.364, 0.533), (0.750, 0.533)], margin=(0.030, 0.016)),
        TextRecognitionElement("marvelous",  pos=[(0.364, 0.574), (0.750, 0.574)], margin=(0.030, 0.016)),
        TextRecognitionElement("perfect",    pos=[(0.364, 0.616), (0.750, 0.616)], margin=(0.030, 0.016)),
        TextRecognitionElement("great",      pos=[(0.364, 0.660), (0.750, 0.660)], margin=(0.030, 0.016)),
        TextRecognitionElement("good",       pos=[(0.364, 0.701), (0.750, 0.701)], margin=(0.030, 0.016)),
        TextRecognitionElement("ok",         pos=[(0.364, 0.744), (0.750, 0.744)], margin=(0.030, 0.016)),
        TextRecognitionElement("miss",       pos=[(0.364, 0.784), (0.750, 0.784)], margin=(0.030, 0.016)),
        TextRecognitionElement("ex_score",   pos=[(0.364, 0.823), (0.750, 0.823)], margin=(0.030, 0.016)),
        # User inputs
        FieldElement("song_id"),  # Display the field to know if it's set
        FieldElement("title"),
        FieldElement("artist"),
        FieldElement("difficulty", choices=difficulties),
        FieldElement("level"),
        FieldElement("score"),
        FieldElement("failed"),
        FieldElement("combo"),
        FieldElement("marvelous"),
        FieldElement("perfect"),
        FieldElement("great"),
        FieldElement("good"),
        FieldElement("ok"),
        FieldElement("miss"),
        FieldElement("ex_score"),
        TextBoxElement("level", rect=[(0.330, 0.138, 0.360, 0.182), (0.640, 0.138, 0.670, 0.182)]),
        # Derived values 
        SteppedValueElement("score_grade", "score", {
            990000: "AAA",
            950000: "AA+",
            900000: "AA",
            890000: "AA-",
            850000: "A+",
            800000: "A",
            790000: "A-",
            750000: "B+",
            700000: "B",
            690000: "B-",
            650000: "C+",
            600000: "C",
            590000: "C-",
            550000: "D+",
            0: "D",
        }),
        FormattedValueElement("stage", "${style}.${song_id}.${difficulty}"),
        ComputedValueElement("stage_display", """let p = V.difficulty == null ? '?' : (V.difficulty == 'BEGINNER' ? 'BEG' : `${V.difficulty[0]}${V.style}`); `[${p} ${V.level ?? '?'}] ${V.title ?? '???'}`"""),
        ComputedValueElement("grade", """V.failed ? 'E' : V.score_grade"""),
        DatabaseValuesElement(
            "ddr.songs.db", "charts",
            result_fields = ["steps"],
            where_fields = ["song_id", "style", "difficulty"],
        ),
    ]

    # Duplicate elements for solo plays
    if player_count == 1:
        new_elements = []

        def duplicate_element(elem, typ: type, field: str) -> bool:
            if isinstance(elem, typ) and len(getattr(elem, field)) > 1:
                new_elements.extend(dataclasses.replace(elem, **{field: [item]}) for item in getattr(elem, field))
                return True
            else:
                return False

        for elem in elements:
            if duplicate_element(elem, TextRecognitionElement, "pos"):
                continue
            if duplicate_element(elem, TextBoxElement, "rect"):
                continue
            if duplicate_element(elem, ImageMatchingElement, "image_rect"):
                continue
            new_elements.append(elem)
        elements = new_elements

    return GameScreen(
        features_id = f"ddr_{version_code}",
        player_count = player_count,
        props = {
            "steps": GameProp("Steps", optional=True),
            "score_grade": GameProp("Score-based grade", "str"),
        },
        elements = elements,
        # Note: because NG count is not provided, we cannot completely check the step count
        messages_code = """
            const items = []
            if (V.level != null && (V.level < 1 || V.level > 20)) {
                items.push({key: "level", message: `Level value is out of range`})
            }
            if (V.ex_score != null) {
                const expected = 3 * (V.marvelous + V.ok) + 2 * V.perfect + V.great
                if (V.ex_score != expected) {
                    items.push({key: "ex_score", message: `EX Score does not match judgements (expect ${expected})`})
                }
            }
            if (V.steps != null) {
                const judgements = V.marvelous + V.ok + V.perfect + V.great + V.miss
                if (V.steps < judgements) {
                    items.push({key: null, message: `Too many judgements: ${judgements} > ${V.steps}`})
                }
                const maxPoints = 5 * V.steps
                const points = (5 * (V.marvelous + V.perfect + V.ok) + 3 * V.great + V.good) * 100000 - (V.perfect + V.great + V.good) * maxPoints
                const expected = Math.floor(points / maxPoints) * 10
                if (V.score != expected) {
                    items.push({key: "score", message: `Score does not match judgements (expect ${expected})`})
                }
            } else if (V.song_id != null && V.difficulty != null) {
                items.push({key: null, message: 'Unknown step count for this chart, score not fully checked'})
            }
            JSON.stringify(items)
        """,
        **kwargs,
    )


def create_exporter(style: str, game_version: str) -> GameExporter:
    version_code = game_version.lower()
    meta_json = json.dumps({
        "game": "ddr",
        "playtype": style,
        "service": "ScoreShot",
        "version": version_code,
    })

    return GameExporter(
        id = f"tachi_ddr_{style.lower()}_{version_code}",
        name = f"Tachi DDR {game_version} ({style})",
        filter_values = {"style": style, "game_version": game_version},
        header = f'{{"meta":{meta_json},"scores":[',
        footer = ']}',
        score_separator = ",",
        score_code = """
            let lamp = 'CLEAR';
            if (V.grade == 'E') lamp = 'FAILED';
            else if (V.miss == 0) {
                lamp = (() => {
                    if (V.good > 0) return '';
                    if (V.great > 0) return 'GREAT ';
                    if (V.perfect > 0) return 'PERFECT ';
                    return 'MARVELOUS ';
                })() + 'FULL COMBO';
            }
            JSON.stringify({
                score: V.score,
                lamp: lamp,
                matchType: "inGameID",
                identifier: `${V.song_id}`,
                difficulty: V.difficulty,
                timeAchieved: S.playedAt,
                judgements: {
                    MARVELOUS: V.marvelous,
                    PERFECT: V.perfect,
                    GREAT: V.great,
                    GOOD: V.good,
                    MISS: V.miss,
                    OK: V.ok,
                },
                optional: {
                    exScore: V.ex_score,
                    maxCombo: V.combo,
                },
                comment: V.comment,
            })
        """,
    )


register_game(
    Game(
        id = "ddr",
        full_name = "Dance Dance Revolution",
        short_name = "DDR",
        details = ["marvelous", "perfect", "great", "good", "ok", "miss", "grade", "combo"],
        props = {
            "stage":        GameProp("Song",       format="str"),
            "game_version": GameProp("Version",    format="str"),
            "song_id":      GameProp("Song ID",    format="int"),
            "title":        GameProp("Title",      format="str"),
            "artist":       GameProp("Artist",     format="str"),
            "difficulty":   GameProp("Difficulty", format="str"),
            "level":        GameProp("Level",      ),
            "score":        GameProp("Score",      ),
            "failed":       GameProp("Failed",     format="bool"),
            "grade":        GameProp("Grade",      format="str"),
            "combo":        GameProp("Max combo",  ),
            "marvelous":    GameProp("Marvelous",  ),
            "perfect":      GameProp("Perfect",    ),
            "great":        GameProp("Great",      ),
            "good":         GameProp("Good",       ),
            "ok":           GameProp("OK",         ),
            "miss":         GameProp("Miss",       ),
            "ex_score":     GameProp("Ex Score",   optional=True),
        },
        asset_builder = build_assets,
    ),
    [
        create_screen(
            id = "ddr_a_sp",
            name = "DDR A (SP)",
            style = "SP",
            game_version = "A",
            player_count = 1,
        ),
        create_screen(
            id = "ddr_a_dp",
            name = "DDR A (DP)",
            style = "DP",
            game_version = "A",
            player_count = 1,
        ),
        create_screen(
            id = "ddr_a_vs",
            name = "DDR A (VS)",
            style = "SP",
            game_version = "A",
            player_count = 2,
        ),
        create_screen(
            id = "ddr_a20_sp",
            name = "DDR A20 (SP)",
            style = "SP",
            game_version = "A20",
            player_count = 1,
        ),
        create_screen(
            id = "ddr_a20_dp",
            name = "DDR A20 (DP)",
            style = "DP",
            game_version = "A20",
            player_count = 1,
        ),
        create_screen(
            id = "ddr_a20_vs",
            name = "DDR A20 (VS)",
            style = "SP",
            game_version = "A20",
            player_count = 2,
        ),
    ],
    [
        create_exporter(style, version)
        for version in ("A", "A20")
        for style in STYLES
    ],
)

