"""README 흐름 그림 다시 그리기: python docs/assets/render_flow.py → docs/assets/ripple-flow.png"""
from pathlib import Path
from playwright.sync_api import sync_playwright

here = Path(__file__).resolve().parent
with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page(viewport={"width": 1280, "height": 400}, device_scale_factor=2)
    pg.goto((here / "flow.html").as_uri())
    pg.locator("#cap").screenshot(path=str(here / "ripple-flow.png"))
    b.close()
print("docs/assets/ripple-flow.png")
