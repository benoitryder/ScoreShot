"""
Tools to generate tools for debug/tests based on HTML/CSS/JS
"""
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Self

from .games import GameScreen
from .images import open_cv_image

HTML_CSS_STYLE = r"""
.container {
  display: flex;
  gap: 20px;
}
.image-list {
  padding: 10px;
}
#logs {
  font-family: monospace;
}
"""

SVG_CSS_STYLE = r"""
.titem {
  stroke: #f00;
  stroke-width: 4;
  fill: transparent;
  opacity: 90%;
}
"""

SVG_SCRIPT = r"""
let currentClibpboardContent = "";
function updateClibpboard(text, append) {
    if (!append) {
        currentClibpboardContent = "";
    }
    currentClibpboardContent += text;
    navigator.clipboard.writeText(currentClibpboardContent);
}

function onItemClick(e) {
    updateClibpboard(e.target.dataset.clipboard + "\n", e.shiftKey)
}

let previousImagePos = null;
function onImageClick(e) {
    const bbox = e.target.getBBox();
    const newPos = {
        x: e.offsetX / bbox.width,
        y: e.offsetY / bbox.height,
    };
    const formatPos = (xy) => `${xy.x.toFixed(3)},${xy.y.toFixed(3)}`;
    const formatPyPos = (x, y) => `(${x.toFixed(3)}, ${y.toFixed(3)})`;

    const lines = [];
    lines.push(`Current:  ${formatPos(newPos)}`);
    if (previousImagePos) {
        const dist = {
            x: Math.abs(newPos.x - previousImagePos.x),
            y: Math.abs(newPos.y - previousImagePos.y),
        };
        lines.push(`Previous: ${formatPos(previousImagePos)} → ${formatPos(dist)}`);
    } else {
    lines.push(`Previous: -`);
    }
    lines.push();
    lines.push(`ScreenValue("", "", pos=[${formatPyPos(newPos.x, newPos.y)}]),`);
    if (previousImagePos) {
        const cx = (previousImagePos.x + newPos.x) / 2;
        const cy = (previousImagePos.y + newPos.y) / 2;
        const mx = 0.6 * Math.abs(previousImagePos.x - newPos.x);
        const my = 0.6 * Math.abs(previousImagePos.y - newPos.y);
        lines.push(`ScreenValue("", "", pos=[${formatPyPos(cx, cy)}], margin=${formatPyPos(mx, my)}),`);
    }
    setLogText(lines.join('\n'));

    previousImagePos = newPos;
}
"""

HTML_SCRIPT = """
function onChangeImage(e) {
    document.getElementById('bgimage').href.baseVal = e.target.dataset.path;
}
function setLogText(text) {
    document.getElementById('logs').textContent = text;
}
"""

def average(iterable) -> float:
    items = list(iterable)
    return sum(items) / len(items)


class TextItem:
    """Data on text recognized on an image"""
    text: str
    confidence: float
    # Corner coordinates in [0..1] range, 4 items
    corners: list[tuple[int, int]]

    @classmethod
    def from_data(cls, data: dict) -> Self:
        return cls(data["text"], data["confidence"], [(pt["x"], pt["y"]) for pt in data["corners"]])

    def center(self) -> tuple[float, float]:
        return (average(x for x, _ in self.corners), average(y for _, y in self.corners))

    def size(self) -> tuple[float, float]:
        sx = max(x for x, _ in self.corners) - min(x for x, _ in self.corners)
        sy = max(y for _, y in self.corners) - min(y for _, y in self.corners)
        return (sx, sy)


def generate_ocr_page(ref_image_path: Path, other_image_paths: list[Path], screen: GameScreen | None, text_items: list[TextItem], output: Path):
    """Generate an HTML page to check OCR results"""

    ref_image = open_cv_image(ref_image_path)
    ref_h, ref_w = ref_image.shape[:2]
    image_href_path = str(ref_image_path.relative_to(output.parent, walk_up=True))

    html = ET.Element("html")
    style = ET.SubElement(html, "style")
    style.text = HTML_CSS_STYLE
    body = ET.SubElement(html, "body")
    container = ET.SubElement(body, "div")
    container.attrib["class"] = "container"

    if ref_w >= ref_h:
        svg_w = min(ref_w, 1440)
        svg_h = int(svg_w * ref_h / ref_w)
    else:
        svg_h = min(ref_h, 1080)
        svg_w = int(svg_h * ref_w / ref_h)

    svg = ET.SubElement(container, "svg", width=str(svg_w), height=str(svg_h))
    defs = ET.SubElement(svg, "defs")
    style = ET.SubElement(defs, "style")
    style.text = SVG_CSS_STYLE

    image_elem = ET.SubElement(svg, "image", id="bgimage", width=str(svg_w), height=str(svg_h), href=image_href_path)
    image_elem.attrib["onclick"] = "onImageClick(event)"

    overlay = ET.SubElement(svg, "g")
    overlay.attrib["transform"] = f"scale({svg_w / ref_w})"

    if screen is not None:
        for value in screen.props:
            for pos in value.pos:
                x, y, w, h = value.rect(pos)
                elem = ET.SubElement(overlay, "rect")
                elem.attrib["x"] = str(x * svg_w)
                elem.attrib["y"] = str(y * svg_h)
                elem.attrib["width"] = str(w * svg_w)
                elem.attrib["height"] = str(h * svg_h)
                elem.attrib["class"] = "titem"
                title = ET.SubElement(elem, "title")
                title.text = value.key

    for item in text_items:
        cx, cy = item.center()
        sx, sy = item.size()
        margin_x, margin_y = (sx / ref_w) * 0.5, (sy / ref_h) * 0.5
        elem = ET.SubElement(overlay, "polygon")
        elem.attrib["points"] = " ".join(f"{x},{y}" for x, y in item.corners)
        elem.attrib["onclick"] = "onItemClick(event)"
        elem.attrib["data-clipboard"] = f"""ScreenValue("", "", pos=[({cx / ref_w:.3f}, {cy / ref_h:.3f})], margin=({margin_x:.3f}, {margin_y:.3f})),"""
        title = ET.SubElement(elem, "title")
        title.text = f"{int(100*item.confidence)}% | ({cx},{cy}) | {item.text}"
        elem.attrib["class"] = "titem"

    script = ET.SubElement(svg, "script")
    script.text = SVG_SCRIPT

    # Set namespace at the end as an attribute, to avoid having to set namespaces when creating elements
    svg.attrib["xmlns"] = "http://www.w3.org/2000/svg"

    def image_div_input(parent, path: Path, checked: bool = False):
        div = ET.SubElement(parent, "div")
        label = ET.SubElement(div, "label")
        input = ET.SubElement(label, "input", type="radio", name="svgimage")
        input.attrib["data-path"] = str(path.relative_to(output.parent, walk_up=True))
        input.attrib["onchange"] = "onChangeImage(event)"
        input.tail = f" {path.name}"
        if checked:
            input.attrib["checked"] = "checked"
        return div

    imglist = ET.SubElement(container, "div")
    imglist.attrib["class"] = "image-list"
    fieldset = ET.SubElement(imglist, "fieldset")
    image_div_input(fieldset, ref_image_path, True)
    for image in other_image_paths:
        image_div_input(fieldset, image)

    logs = ET.SubElement(body, "pre")
    logs.attrib["id"] = "logs"

    script = ET.SubElement(body, "script")
    script.text = HTML_SCRIPT

    ET.indent(html)
    with output.open("wb") as f:
        f.write(b"<!DOCTYPE html>\n")
        f.write(ET.tostring(html))
