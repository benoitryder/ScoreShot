import argparse
import json
import sys
from pathlib import Path

import cv2 as cv

from .games import GAME_SCREENS, GAMES, build_game_assets
from .images import (
    ImageFeatures,
    apply_homography,
    find_homography,
    open_cv_image,
    rescale_homography,
    resize_image,
)
from .web import TextItem, generate_ocr_page


def command_html(_parser, args):
    screen = GAME_SCREENS.get(args.text_data)
    text_items = []
    if screen is None:
        with open(Path(args.text_data)) as f:
            data = json.load(f)
        text_items = [TextItem.from_data(v) for v in data]

    generate_ocr_page(args.reference, args.images, screen, text_items, args.output)


def command_warp(_parser, args):
    ref_features = ImageFeatures.load_file(args.features)

    pic_path = Path(args.picture)
    pic_image = open_cv_image(pic_path)
    pic_scale = args.picture_scale
    if pic_scale is not None:
        pic_image_feat = resize_image(pic_image, pic_scale)
    else:
        pic_image_feat = pic_image

    pic_features = ImageFeatures.from_image(pic_image_feat)
    homography = find_homography(pic_features, ref_features)
    if homography is None:
        raise RuntimeError("Cannot match reference and picture images")

    if args.width is None:
        ref_scale = 1
    else:
        if args.width < 10:
            # Assume ratio
            ref_scale = pic_image.shape[1] * args.width / ref_features.width
        else:
            # Assume pixel count
            ref_scale = args.width / ref_features.width
    homography = rescale_homography(homography, pic_scale, ref_scale)

    result_size = (int(ref_features.width * ref_scale), int(ref_features.height * ref_scale))
    result = apply_homography(pic_image, homography, result_size)
    cv.imwrite(Path(args.output), result)


def command_features(_parser, args):
    for image_path in args.images:
        print(f"Process image {image_path}")

        image = open_cv_image(image_path)
        width = new_width = image.shape[1]
        if args.scale is not None:
            new_width = new_width * args.scale
        if args.max_width is not None:
            new_width = min(new_width, args.max_width)

        if new_width != width:
            scale = new_width / width
            print(f"  rescale: {width} → {new_width} ({round(scale, 2)})")
            image = cv.resize(image, None, fx=scale, fy=scale, interpolation=cv.INTER_CUBIC)

        features = ImageFeatures.from_image(image)
        print(f"  keypoints: {len(features.keypoints)}")

        name = image_path.name.split(".", 1)[0]
        features.dump_file(args.output / f"{name}.features.gz")


def command_assets(parser, args):
    output_dir = args.output or Path(__file__).parents[1] / "app/src/main/assets/games"
    output_dir.mkdir(exist_ok=True)

    # Note: can't compare with time.time(), because it's not synced with filesystem
    if args.check:
        initial_times = {p: p.stat().st_mtime for p in output_dir.rglob("*") if p.is_file()}

    if not args.games:
        game_ids = GAMES.keys()
    else:
        for game_id in args.games:
            if game_id not in GAMES:
                parser.error(f"Invalid game ID: {game_id}")
        game_ids = args.games

    for game_id in game_ids:
        build_game_assets(output_dir, game_id, args.force)

    if args.check:
        for path in (p for p in output_dir.rglob("*") if p.is_file()):
            initial_time = initial_times.get(path)
            if initial_time is not None and path.stat().st_mtime <= initial_time:
                print(f"NOTICE: File not updated: {path}")

def main():
    parser = argparse.ArgumentParser()
    subparsers = parser.add_subparsers(dest="command", help="command")

    subparser = subparsers.add_parser("html", help="Generate HTML file from images and JSON text data")
    subparser.add_argument("-t", "--text-data", required=True, help="Path to a a .text.json or screen name")
    subparser.add_argument("-r", "--reference", type=Path, required=True, help="Reference image")
    subparser.add_argument("-o", "--output", type=Path, required=True, help="Output HTML file")
    subparser.add_argument("images", nargs="*", type=Path, help="Alternative image, should use the same ratio as reference image")

    subparser = subparsers.add_parser("warp", help="Detect reference in picture, wrap picture to reference")
    subparser.add_argument("picture", help="Picture to warp")
    subparser.add_argument("-o", "--output", required=True, help="Target file")
    subparser.add_argument("-f", "--features", required=True, help="Feature of the reference image")
    subparser.add_argument("-w", "--width", type=float, help="Target image width (integer pixels or picture ratio)")
    subparser.add_argument("--picture-scale", type=float, help="Rescale the picture before computing its keypoints")

    subparser = subparsers.add_parser("features", help="Generate image features files")
    subparser.add_argument("images", nargs="+", type=Path, help="Images to generate features for")
    subparser.add_argument("-o", "--output", type=Path, default=Path(), help="Output directory")
    subparser.add_argument("-s", "--scale", type=float, help="Scale to apply to image, to limit point count")
    subparser.add_argument("-w", "--max-width", type=int, help="Maximum width for image, increase scale ever more if needed")

    subparser = subparsers.add_parser("assets", help="Generate all app asset files with game and screen data")
    subparser.add_argument("games", nargs="*", help="IDs of games to generate, all games if empty")
    subparser.add_argument("-o", "--output", type=Path, default=None, help="Output directory, defaults to subdirectory used by the app")
    subparser.add_argument("-f", "--force", action="store_true", default=False, help="Forcily overwrite existing files")
    subparser.add_argument("-c", "--check", action="store_true", default=False, help="Check for (extra) files, not regenerated")

    args = parser.parse_args()
    globals()[f"command_{args.command.replace("-", "_")}"](parser, args)


if __name__ == "__main__":
    sys.exit(main())
