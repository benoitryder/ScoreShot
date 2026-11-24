"""
Tools to work with images
"""
import gzip
import struct
from collections.abc import Sequence
from dataclasses import dataclass
from pathlib import Path
from typing import (
    BinaryIO,  #XXX Use io.Writer / io.Reader when available
    Self,
)

import cv2 as cv
import numpy as np

Image = np.ndarray

def read_unpack(f: BinaryIO, fmt: str) -> tuple:
    n = struct.calcsize(fmt)
    return struct.unpack(fmt, f.read(n))

def write_pack(f: BinaryIO, fmt: str, *values) -> None:
    f.write(struct.pack(fmt, *values))


@dataclass
class ImageFeatures:
    """Data to detect and match an image"""

    width: int
    height: int
    keypoints: Sequence[cv.KeyPoint]
    descriptors: np.ndarray

    @classmethod
    def from_image(cls, image: Image) -> Self:
        """Compute new fatures from a file"""
        sift = cv.SIFT_create()
        if image.shape[-1] == 4:
            mask = np.array(image[:,:,3] == 255, dtype=np.uint8)
        else:
            mask = None
        keypoints, descriptors = sift.detectAndCompute(image, mask=mask)
        return cls(image.shape[1], image.shape[0], keypoints, descriptors)

    @classmethod
    def load_file(cls, path: Path) -> Self:
        """Load features from a gzip file"""
        with gzip.open(path, "rb") as f:
            return cls.load_stream(f)

    @classmethod
    def load_stream(cls, f: BinaryIO) -> Self:
        """Load features from a binary file object"""
        width, height, count = read_unpack(f, ">iiL")
        keypoints = []
        for i in range(count):
            x, y, size, angle, response, octave = read_unpack(f, ">fffffi")
            keypoints.append(cv.KeyPoint(x, y, size, angle, response, octave, -1))
        desc_data = f.read(count * 128 * 4)
        assert len(desc_data) == count * 128 * 4
        descriptors = np.frombuffer(desc_data, dtype=np.float32).reshape((count, 128))
        descriptors = descriptors.astype(descriptors.dtype.newbyteorder(">"))

        assert not f.read()
        return cls(width, height, keypoints, descriptors)

    def dump_file(self, path: Path) -> None:
        """Dump features to a gzip file"""
        with gzip.open(path, "w") as f:
            return self.dump_stream(f)

    def dump_stream(self, f: BinaryIO) -> None:
        """Dump features to a binary file object"""
        write_pack(f, ">iiL", self.width, self.height, len(self.keypoints))
        for kp in self.keypoints:
            assert kp.class_id == -1
            write_pack(f, ">fffffi", kp.pt[0], kp.pt[1], kp.size, kp.angle, kp.response, kp.octave)
        f.write(self.descriptors.astype(self.descriptors.dtype.newbyteorder(">")))


def open_cv_image(path: Path) -> Image:
    """Open an OpenCV image from a path, handle error"""
    image = cv.imread(path, cv.IMREAD_UNCHANGED)
    if image is None:
        raise RuntimeError(f"Failed to load image {path}")
    return image

def resize_image(image: Image, scale: float) -> Image:
    return cv.resize(image, None, fx=scale, fy=scale, interpolation=cv.INTER_CUBIC)

def compute_image_hash(image: Image | Path) -> bytes:
    """Compute pHash of an OpenCV image"""
    return cv.img_hash.pHash(image).tobytes()

def compute_image_bitmask(image: Image, new_size: tuple[int, int]) -> bytes:
    assert image.ndim == 3 and image.shape[2] == 4, "Image has no alpha layer"
    resized = cv.resize(image, new_size, interpolation=cv.INTER_AREA)
    mask = resized[:,:,3] > 0
    return np.packbits(mask.flatten()).tobytes()

def hash_distance(h1: int, h2: int) -> int:
    assert h1 >= 0 and h2 >= 0
    return sum(1 for c in bin(h1 ^ h2)[2:] if c == "1")

def find_homography(src: ImageFeatures, dst: ImageFeatures) -> np.ndarray | None:
    """Find homography that maps src image to dst image"""

    #XXX Tweak parameters?
    FLANN_INDEX_KDTREE = 1
    index_params = dict(algorithm = FLANN_INDEX_KDTREE, trees = 5)
    search_params = dict(checks = 50)
    flann = cv.FlannBasedMatcher(index_params, search_params)
    matches = flann.knnMatch(dst.descriptors, src.descriptors, k=2)
    # Filter good matches
    good = [mn[0] for mn in matches if len(mn) >= 2 and mn[0].distance < 0.7 * mn[1].distance]
    # Fail if there isn't enough good points (thresholds are arbitrary)
    if len(good) < 20:
        return None

    # Find homography
    src_points = np.float32([src.keypoints[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
    dst_points = np.float32([dst.keypoints[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    homography, _mask = cv.findHomography(src_points, dst_points, cv.RANSAC, 5.0)
    return homography

def rescale_homography(homography: np.ndarray, src_scale: float | None, dst_scale: float | None) -> np.ndarray:
    """Rescale homography, apply scale to src and dst"""
    if dst_scale is not None:
        homography = np.matmul(np.diag((dst_scale, dst_scale, 1)), homography)
    if src_scale is not None:
        homography = np.matmul(homography, np.diag((src_scale, src_scale, 1)))
    return homography

def apply_homography(src: Image, homography: np.ndarray, size: tuple[int, int]) -> Image:
    """Apply homography to src image"""
    return cv.warpPerspective(src, homography, size)

