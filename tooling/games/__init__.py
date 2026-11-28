"""
Elements to define games and screens

Most elements are Python equivalents of Kotlin classes.

Javascript MUST return string values. 
When working on a score, score values are set on a global `V` object.
"""
import base64
import dataclasses
import json
import re
import textwrap
from collections.abc import Callable
from dataclasses import dataclass, is_dataclass
from pathlib import Path
from typing import Literal

from ..images import (
    Image,
    ImageFeatures,
    compute_image_bitmask,
    compute_image_hash,
    open_cv_image,
    resize_image,
)

DATA_DIR = Path(__file__).parents[2] / "data"


def xy_tuple_to_dict(value: tuple[float, float]) -> dict:
    x, y = value
    return {"x": x, "y": y}

def rect_tuple_to_dict(value: tuple[float, float, float, float]) -> dict:
    x0, y0, x1, y1 = value
    return {"x0": x0, "y0": y0, "x1": x1, "y1": y1}

def snake_to_camel(s: str) -> str:
    return re.sub(r"_([a-z])", lambda m: m.group(1).upper(), s)

def as_data(obj) -> dict:
    if hasattr(obj, "as_data"):
        return obj.as_data()
    else:
        return default_as_data(obj)

def default_as_data(obj) -> dict:
    if is_dataclass(obj):
        return {
            snake_to_camel(field.name): as_data(getattr(obj, field.name))
            for field in dataclasses.fields(obj)
            if not (field.default in (True, False, None) and getattr(obj, field.name) is field.default)
        }
    elif isinstance(obj, list):
        return [as_data(v) for v in obj]
    elif isinstance(obj, dict):
        # Assume key is serializable
        return {k: as_data(v) for k, v in obj.items()}
    elif isinstance(obj, bytes):
        return base64.b64encode(obj).decode()
    else:
        return obj


@dataclass
class GameProp:
    # Human readable name
    display_name: str
    # Value data format
    format: Literal["str", "int", "bool"] = "int"
    # True if value may be left empty/null
    optional: bool = False

@dataclass
class ScreenElement:
    type: str = dataclasses.field(init=False)

@dataclass
class FieldElement(ScreenElement):
    """Field to edit a value"""
    # Game value key
    key: str
    # Accepted text values (only if value format is `str`)
    choices: dict[str, str] | None = None

    def __post_init__(self):
        self.type = "field"
        if self.choices is not None:
            # Note: format is not checked
            assert len(self.choices) >= 1

@dataclass
class TextRecognitionElement(ScreenElement):
    """Get value from text on screen"""
    # Game value key
    key: str
    # Expected text position on the (warped) screen, in relative coordinates
    # 1 value for common values, 1 value per player otherwise
    pos: list[tuple[float, float]]
    # Tolerancy margin for text position
    margin: tuple[float, float]
    # Accepted text values (only if value format is `str`)
    choices: dict[str, str] | None = None

    def __post_init__(self):
        self.type = "textRecognition"
        assert len(self.pos) > 0
        if self.choices is not None:
            # Note: format is not checked
            assert len(self.choices) >= 1

    def as_data(self) -> dict:
        data = default_as_data(self)
        data["pos"] = [xy_tuple_to_dict(v) for v in self.pos]
        data["margin"] = xy_tuple_to_dict(self.margin)
        return data

    def rect(self, pos: tuple[float, float]) -> tuple[float, float, float, float]:
        return (
            pos[0] - self.margin[0],
            pos[1] - self.margin[1],
            2 * self.margin[0],
            2 * self.margin[1],
        )

@dataclass
class TextBoxElement(ScreenElement):
    """
    Get value from a text on screen at a fixed position

    This element can be used as fallback if automated detection does not work.
    Text is not made editable automatically.
    """
    # Game value key
    key: str
    # Expected text rectangle on the (warped) screen, in relative coordinates
    # 1 value for common values, 1 value per player otherwise
    rect: list[tuple[float, float, float, float]]
    # Accepted text values (only if value format is `str`)
    choices: dict[str, str] | None = None

    def __post_init__(self):
        self.type = "textBox"
        assert len(self.rect) > 0
        if self.choices is not None:
            # Note: format is not checked
            assert len(self.choices) >= 1

    def as_data(self) -> dict:
        data = default_as_data(self)
        data["rect"] = [rect_tuple_to_dict(v) for v in self.rect]
        return data

@dataclass
class ConstantValueElement(ScreenElement):
    """Set a constant value"""
    # Game value key
    key: str
    # Value to set
    value: str | int | bool

    def __post_init__(self):
        self.type = "constantValue"

@dataclass
class FormattedValueElement(ScreenElement):
    """Set a string value built from other values"""
    # Game value key
    key: str
    # Formatting string
    # Value is a kotlin-like formatting string (ex. `"${key1} ${key2}"`)
    format: str

    def __post_init__(self):
        self.type = "formattedValue"

@dataclass
class ComputedValueElement(ScreenElement):
    """Set a value computed from other values"""
    # Game value key
    key: str
    # Javascript code that compute the value
    code: str

    def __post_init__(self):
        self.type = "computedValue"
        self.code = textwrap.dedent(self.code).strip()

@dataclass
class SteppedValueElement(ScreenElement):
    """Map an integer value to a string, using step values"""
    # Target game value key
    key: str
    # Source integer value, that will be mapped
    source: str
    # Steps and mapped strings
    steps: dict[int, str]

    def __post_init__(self):
        self.type = "steppedValue"

@dataclass
class ImageMatchingElement(ScreenElement):
    """Get a value by matching an image, using a hash"""

    # Use an indirection to avoid processing the images when loading the module
    @dataclass
    class Item:
        # Score value
        value: str | int | bool
        # Image file to load
        image_path: Path

        def resolve(self) -> "ImageMatchingElement.ResolvedItem":
            image = open_data_image(self.image_path)
            return ImageMatchingElement.ResolvedItem(
                hash = int.from_bytes(compute_image_hash(image), signed=True),
                value = self.value,
                mask = compute_image_bitmask(image, (32, 32)),
            )

        def as_data(self) -> dict:
            return as_data(self.resolve())

    @dataclass
    class ResolvedItem:
        # Hash value (8 bytes, signed)
        hash: int
        # Score value
        value: str | int | bool
        # Mask applied to the 32x32 image used to compute the hash
        # Serialized as a bitmask, row major 
        mask: bytes | None = None

    # Game value key
    key: str
    # List of `(hash, value)
    values: list[Item]
    # Coordinates of image to search by hash (x0, y0, x1, y1)
    # 1 value for common values, 1 value per player otherwise
    image_rect: list[tuple[float, float, float, float]]
    # Maximum hash distance for a match
    max_distance: int
    # Default value, if no item matched
    default_value: str | int | bool | None = None

    def __post_init__(self):
        self.type = "imageMatching"

    def as_data(self) -> dict:
        data = default_as_data(self)
        data["imageRect"] = [rect_tuple_to_dict(v) for v in self.image_rect]
        return data

@dataclass
class DatabaseImageMatchingElement(ScreenElement):
    """Get values by matching an image with a database, using a hash"""
    # Database name to use for search
    database: str
    # Database table to use for search
    table: str
    # Field with row unique identifier
    id_field: str
    # Fields to search for, must match `Game.props` keys
    result_fields: list[str]
    # Field with image hash
    image_field: str
    # Coordinates of image to search by hash (x0, y0, x1, y1)
    # 1 value for common values, 1 value per player otherwise
    image_rect: list[tuple[float, float, float, float]]

    def __post_init__(self):
        self.type = "databaseImageMatching"

    def as_data(self) -> dict:
        data = default_as_data(self)
        data["imageRect"] = [rect_tuple_to_dict(v) for v in self.image_rect]
        return data

@dataclass
class DatabaseTextSearchElement(ScreenElement):
    """Search field, match in database"""
    # Database name to use for search
    database: str
    # Database table to use for search
    table: str
    # Field with row unique identifier
    id_field: str
    # Fields to search for, must match `Game.props` keys
    result_fields: list[str]
    # Field used for text search, none if disabled
    text_field: str
    # Field placeholder, only needed if `text_field` is set
    text_display: str

    def __post_init__(self):
        self.type = "databaseTextSearch"

@dataclass
class DatabaseValuesElement(ScreenElement):
    """Find value in database from other fields"""
    # Database name to use for search
    database: str
    # Database table to use for search
    table: str
    # Result fields, must match `Game.props` keys
    result_fields: list[str]
    # Fields to match in the query's `WHERE` clause, must match `Game.props` keys
    where_fields: list[str]

    def __post_init__(self):
        self.type = "databaseValues"

@dataclass
class GameScreen:
    # Screen identifier (globally unique, should be prefixed by game)
    id: str
    # Screen name (human readable)
    name: str
    # Features file (without `.features` suffix)
    features_id: str
    # Player count (must match `text_locations.pos` values)
    player_count: int
    # Extra score properties, specific to the screen
    props: dict[str, GameProp]
    # Game screen elements to fill game props
    #
    # Action elements are executed in order.
    elements: list[ScreenElement]
    # Code that generate warnings
    # Result must the JSON serialization of a list of objects with the following properties:
    # - key (optional): if set, game value associated to the warning
    # - message: warning message
    messages_code: str | None = None
    # Game identifier (set by `register_game()` to match `Game.id`)
    game_id: str = ""

    def __post_init__(self):
        assert "." not in self.id, "'.' not allowed in IDs"
        if self.messages_code is not None:
            self.messages_code = textwrap.dedent(self.messages_code).strip()

    def dump_file(self, path: Path) -> None:
        with open(path, "w") as f:
            return json.dump(as_data(self), f)

    def write_asset_files(self, output_dir: Path, force: bool):
        # Always forcily rewrite `.screen.json` as it's quite fast
        path = f"{self.id}.screen.json"
        print(f"Generate screen file {path}")
        with open(output_dir / path, "w") as f:
            return json.dump(as_data(self), f)


@dataclass
class GameExporter:
    # Exporter unique identifier
    id: str
    # Exporter name (human readable)
    name: str
    # Filter on score values; only score with matching values will be exported
    filter_values: dict[str, str | int | bool]
    # Content added before scores
    header: str
    # Content added after scores
    footer: str
    # Content placed between scores
    score_separator: str
    # Javascript code that generate a single score from its values
    # An additional global object `S` is set with the following properties:
    # - playedAt: time at which the score was played, UNIX timestamp in milliseconds
    score_code: str
    # Game identifier (set by `register_game()` to match `Game.id`)
    game_id: str = ""

    def __post_init__(self):
        assert "." not in self.id, "'.' not allowed in IDs"
        self.score_code = textwrap.dedent(self.score_code).strip()

    def dump_file(self, path: Path) -> None:
        with open(path, "w") as f:
            return json.dump(as_data(self), f)

    def write_asset_files(self, output_dir: Path, force: bool):
        # Always forcily rewrite `.exporter.json` as it's quite fast
        path = f"{self.id}.exporter.json"
        print(f"Generate exporter file {path}")
        with open(output_dir / path, "w") as f:
            return json.dump(as_data(self), f)


@dataclass
class Game:
    # Game unique identifier
    id: str
    # Full name
    full_name: str
    # Short name
    short_name: str
    # Score properties
    #
    # The following common entries are defined:
    #   score (int), mandatory
    #   stage (str), mandatory
    #   stage_display (str), optional but recommended
    #   comment (str), handled by default
    props: dict[str, GameProp]
    # List of values to display in score details, in order
    details: list[str]
    # Method to generate extra game asset files, including image features files
    asset_builder: Callable[[Path, bool], None] | None = None
    # List of screen IDs using this game, in expected order (set by `register_game()`)
    screens: list[str] | None = None
    # List of exporter IDs using this game, in expected order (set by `register_game()`)
    exporters: list[str] | None = None

    def __post_init__(self):
        assert "score" in self.props, "Missing 'score' value"
        assert self.props["score"].format == "int", "Invalid 'score' format"
        assert not self.props["score"].optional, "'score' must not be optional"
        assert "stage" in self.props, "Missing 'stage' value"
        assert self.props["stage"].format == "str", "Invalid 'stage' format"
        assert not self.props["stage"].optional, "'stage' must not be optional"
        assert all(k in self.props for k in self.details), "All details entries must be in props"

    def as_data(self) -> dict:
        data = default_as_data(self)
        del data["assetBuilder"]
        return data

    def dump_file(self, path: Path) -> None:
        with open(path, "w") as f:
            return json.dump(as_data(self), f)

    def write_asset_files(self, output_dir: Path, force: bool):
        # Always forcily rewrite `.game.json` as it's quite fast
        path = f"{self.id}.game.json"
        print(f"Generate game file {path}")
        with open(output_dir / path, "w") as f:
            json.dump(as_data(self), f)
        if self.asset_builder is not None:
            self.asset_builder(output_dir, force)


# Games indexed, by their ID, filled by `register_games()`
GAMES: dict[str, Game] = {}

# Game screens, indexed by their ID, filled by `register_game()`
GAME_SCREENS: dict[str, GameScreen] = {}

# Game exporters, indexed by their ID, filled by `register_game()`
GAME_EXPORTERS: dict[str, GameExporter] = {}

def register_game(game: Game, screens: list[GameScreen], exporters: list[GameExporter]):
    """Register a game and its screens, finalize their interdependent values"""
    if game.id in GAMES:
        raise ValueError(f"Duplicate game ID: {game.id}")
    if game.screens is not None:
        raise ValueError(f"Screens have been manually set on game {game.id}")
    if game.exporters is not None:
        raise ValueError(f"Exporters have been manually set on game {game.id}")
    game.screens = [screen.id for screen in screens]
    game.exporters = [exporter.id for exporter in exporters]
    GAMES[game.id] = game

    for screen in screens:
        if screen.id in GAME_SCREENS:
            raise ValueError(f"Duplicate game screen ID: {screen.id}")
        if screen.game_id:
            raise ValueError(f"Game ID has been manually set on screen {screen.id}")
        screen.game_id = game.id
        GAME_SCREENS[screen.id] = screen

    for exporter in exporters:
        if exporter.id in GAME_EXPORTERS:
            raise ValueError(f"Duplicate game exporter ID: {exporter.id}")
        if exporter.game_id:
            raise ValueError(f"Game ID has been manually set on exporter {exporter.id}")
        exporter.game_id = game.id
        GAME_EXPORTERS[exporter.id] = exporter



def open_data_image(path: Path) -> Image:
    return open_cv_image(DATA_DIR / path)


def build_features_file(output_dir: Path, image_path: Path | str, *, scale: float | None = None, max_width: int | None = None, force: bool = True) -> None:
    """Build a '.features.gz' from an image; path is relative to the DATA_DIR"""
    if isinstance(image_path, str):
        image_path = Path(image_path)
    name = image_path.name.split(".", 1)[0]
    output_path = output_dir / f"{name}.features.gz"
    if not force and output_path.exists():
        print(f"Skip building features '{name}.features.gz', already exist")
        return

    print(f"Build features for image {image_path} with {scale=}, {max_width=}")
    image = open_data_image(image_path)
    width = new_width = image.shape[1]
    if scale is not None:
        new_width = new_width * scale
    if max_width is not None:
        new_width = min(new_width, max_width)

    if new_width != width:
        resize_scale = new_width / width
        print(f"  rescale: {width} → {new_width} ({round(resize_scale, 2)})")
        image = resize_image(image, resize_scale)

    features = ImageFeatures.from_image(image)
    print(f"  keypoints: {len(features.keypoints)}")
    features.dump_file(output_path)


def build_game_assets(output_dir: Path, game_id: str, force: bool) -> None:
    """Generate assets for the given game, don't remove extra files"""

    game = GAMES.get(game_id)
    if game is None:
        raise KeyError(f"Unknown game: {game_id}")
    assert set(game.screens) == {screen.id for screen in GAME_SCREENS.values() if screen.game_id == game_id}
    game.write_asset_files(output_dir, force)

    for screen in GAME_SCREENS.values():
        if screen.game_id != game_id:
            continue
        screen.write_asset_files(output_dir, force)
        features_path = f"{screen.features_id}.features.gz"
        if not (output_dir / features_path).exists():
            print(f"WARNING: Features file missing for screen {screen.id}: {features_path}") 

    for exporter in GAME_EXPORTERS.values():
        if exporter.game_id != game_id:
            continue
        exporter.write_asset_files(output_dir, force)


# Import submodules to register their elements
from . import ddr as _  # pyrefly: ignore
from . import pump as _  # pyrefly: ignore  # noqa: F401, F811

