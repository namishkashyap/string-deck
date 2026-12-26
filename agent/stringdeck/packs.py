"""Ready-made pages of keys for the apps people use most, with each app's own default shortcuts."""
from . import keys

_ = lambda name, combo, icon="keyboard": (name, combo, icon)
PACKS = {
    "blender": ("Blender", "blender.exe", "#FF9F43", [
        _("Save", "ctrl+s", "save"), _("Search", "f3", "search"), _("Add", "shift+a", "add"), _("Edit mode", "tab", "cube"),
        _("Move", "g", "move"), _("Rotate", "r", "rotate"), _("Scale", "s", "scale"), _("Duplicate", "shift+d", "copy"),
        _("Extrude", "e", "cube"), _("Loop cut", "ctrl+r", "grid"), _("Bevel", "ctrl+b", "cube"), _("Inset", "i", "grid"),
        _("Unwrap", "u", "layers"), _("Shading", "z", "light"), _("X-ray", "alt+z", "eye"), _("Camera view", "num0", "camera"),
        _("Look at it", "numdot", "search"), _("Only this", "numdivide", "fit"), _("Apply", "ctrl+a", "check"), _("Join", "ctrl+j", "link"),
        _("Hide", "h", "eyeoff"), _("Show all", "alt+h", "eye"), _("Undo", "ctrl+z", "undo"), _("Render", "f12", "image")]),
    "photoshop": ("Photoshop", "photoshop.exe", "#4DA3FF", [
        _("Save", "ctrl+s", "save"), _("Undo", "ctrl+z", "undo"), _("Move", "v", "move"), _("Brush", "b", "brush"),
        _("Eraser", "e", "delete"), _("Transform", "ctrl+t", "crop"), _("New layer", "ctrl+shift+alt+n", "add"), _("Copy layer", "ctrl+j", "copy"),
        _("Group", "ctrl+g", "folder"), _("Merge down", "ctrl+e", "layers"), _("Clip to layer", "ctrl+alt+g", "layers"), _("Invert", "ctrl+i", "moon"),
        _("Levels", "ctrl+l", "light"), _("Curves", "ctrl+m", "light"), _("Hue", "ctrl+u", "palette"), _("Deselect", "ctrl+d", "close"),
        _("Flip selection", "ctrl+shift+i", "refresh"), _("Smaller brush", "[", "zoomout"), _("Bigger brush", "]", "zoomin"), _("Fit view", "ctrl+0", "fit"),
        _("Swap colours", "x", "refresh"), _("Export as", "ctrl+shift+alt+w", "image")]),
    "figma": ("Figma", "figma.exe", "#A78BFA", [
        _("Move", "v", "move"), _("Frame", "f", "crop"), _("Rectangle", "r", "crop"), _("Text", "t", "text"),
        _("Pen", "p", "brush"), _("Comment", "c", "chat"), _("Auto layout", "shift+a", "grid"), _("Component", "ctrl+alt+k", "cube"),
        _("Group", "ctrl+g", "folder"), _("Frame it", "ctrl+alt+g", "crop"), _("Duplicate", "ctrl+d", "copy"), _("Undo", "ctrl+z", "undo"),
        _("Zoom to fit", "shift+1", "fit"), _("Zoom to it", "shift+2", "search"), _("Hide panels", "ctrl+\\", "eyeoff"), _("Export", "ctrl+shift+e", "image")]),
    "illustrator": ("Illustrator", "illustrator.exe", "#FF9F43", [
        _("Save", "ctrl+s", "save"), _("Undo", "ctrl+z", "undo"), _("Select", "v", "move"), _("Direct select", "a", "move"),
        _("Pen", "p", "brush"), _("Type", "t", "text"), _("Rectangle", "m", "crop"), _("Ellipse", "l", "crop"),
        _("Shape builder", "shift+m", "cube"), _("Eyedropper", "i", "drop"), _("Group", "ctrl+g", "folder"), _("Ungroup", "ctrl+shift+g", "folder"),
        _("Clip", "ctrl+7", "layers"), _("Compound", "ctrl+8", "layers"), _("Repeat it", "ctrl+d", "redo"), _("Outlines", "ctrl+shift+o", "text"),
        _("Outline view", "ctrl+y", "eye"), _("Fit view", "ctrl+0", "fit")]),
    "painter": ("Substance Painter", "adobe substance 3d painter.exe", "#4CD97B", [
        _("Save", "ctrl+s", "save"), _("Undo", "ctrl+z", "undo"), _("Paint", "1", "brush"), _("Eraser", "2", "delete"),
        _("Projection", "3", "image"), _("Polygon fill", "4", "grid"), _("Smudge", "5", "drop"), _("Clone", "6", "copy"),
        _("3D and 2D", "f1", "window"), _("3D only", "f2", "cube"), _("2D only", "f3", "image"), _("Material view", "m", "palette"),
        _("Next channel", "c", "layers"), _("Next mesh map", "b", "layers"), _("Export", "ctrl+shift+e", "image")]),
}


def shown() -> list:
    return [{"id": k, "name": v[0], "exe": v[1], "keys": len(v[3])} for k, v in PACKS.items()]


def build(pack: str) -> tuple:
    """(name, exe, items) of a ready-made page."""
    name, exe, color, rows = PACKS[pack]
    items = [keys.clean({"name": n, "icon": icon, "color": color, "steps": [{"do": "keys", "keys": combo.split("+")}]}) for n, combo, icon in rows]
    return name, exe, items
