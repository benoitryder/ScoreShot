# ScoreShot

Extract score data from pictures of result screens of video games.

*ScoreShot* has been created with rhythm arcade games in mind, but it is fairly generic and could be adapted to many games.
It provides a way to keep track of one's scores and progression when playing on arcade cabinets without connection services.


## Installation

Pre-built APK can be found on the *Release* page.
If you don't know the architecture of your device, get the `arm64-v8a` release variant (most recent devices use this architecture).

⚠️ Pre-built APKs are NOT signed by a verified developer. [Additional steps](https://support.google.com/android/answer/17588095) may be needed to install those APK.


## Scope and limitations

- *ScoreShot* is not meant to be a full-fledged score tracker. Collected data can be exported as JSON then feed to an existing platform with advanced tracking features.
- Application is in a usable state, but still in development. Forward data compatibility should be ensured.
- Game specific data is currently bundled directly in the APK, as asset files. It is not possible to add new games and screen without rebuilding the application.
- Application targets mobile phones. UX will be pretty poor on other devices.


## How it works

For each supported game screen, *ScoreShot* is provided:

- A reference screenshot
- Position and meaning of values to extract from the screen (score, level, ...)
- How to compute other values derived from the extracted values (e.g. rank derived from score)
- An optional list of checks to warn the user in case of suspicious parsed values

To extract score data from a picture, *ScoreShot* follows this process:

- Find the reference screenshot in the picture.
- Remap the portion of the picture matching the reference screenshot to a clean rectangle.
- Use OCR to detect and "read" values from the remapped image.
- Compute any derived values, depending on specific game screen configuration.

Image processing uses *OpenCV*. OCR uses *PaddleOCR*.


## Game specific data

Game screen configuration is made purely of data, loaded at runtime. Nothing specific to a game is coded directly in the application.
Game specific data is composed of:

- Binary description of reference screenshots, in a format understood by by *OpenCV*.
- JSON description of game specific values.
- JSON description of game screen specific values and elements.
- Additional asset files used by specific game screen elements.

Data is built using Python scripts under `tooling/game/`.


## How to build

### ppocr-sdk dependency

- Get [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) v3.7.0 (from a clone or release archive)
- Apply `PaddleOCR.patch` to *PaddleOCR* source
- Copy `deploy/ppocr-android/ppocr-sdk/` from *PaddleOCR* to *ScoreShot* repository root

Download models from *PaddleOCR* (PP-OCRv6 tiny, links obtained from [here](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/inference_deployment/cross_platform/android_deployment.en.md))
- [Detection model](https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/PP-OCRv6_tiny_det_onnx_infer.tar)
- [Recognition model](https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model/paddle3.0.0/PP-OCRv6_tiny_rec_onnx_infer.tar)

Copy files to `ppocr-sdk/src/main/assets/models/` (create directories as needed)
- From `PP-OCRv6_tiny_det_onnx_infer.tar` copy `inference.onnx` to `det/`
- From `PP-OCRv6_tiny_rec_onnx_infer.tar` copy `inference.onnx` and `inference.yml`to `recet/`

### Game data

Specific game data requires resources not provided in this repository.
They include files freely available but also assets from games themselves.
Check *expected data* comments at the beginning of `tooling/games/*.py`.

To build the game data files run:
```
uv run python3 -m tooling assets
```
This will install required Python dependency and generate the asset files.
Game data files are put in `app/src/main/assets/games/`.

### ScoreShot build

*ScoreShot* can be built normally using Gradle or *Android Studio*.

When using Gradle, target ABIs can be set using `-PtargetAbi=<archs>`. For instance: `-PtargetAbi=arm64-v8a,armeabi-v7a`.


## License

This project is licensed under the GPLv3 License.

