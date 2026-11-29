"""Makes the one malformed test file that cannot be written by hand in Kotlin: a password-protected PDF.

The other malformed files (truncated PDF, 10,000 pages, a PNG declaring 60,000 x 60,000 pixels, an empty file,
non-UTF-8 text, a ZIP named .pdf) are built by MalformedFilesTest itself.

    python scripts/make_malformed_assets.py        (needs PyMuPDF: pip install pymupdf)
"""
import pathlib

import fitz  # PyMuPDF

out = pathlib.Path(__file__).resolve().parent.parent / "app" / "src" / "androidTest" / "assets" / "malformed"
out.mkdir(parents=True, exist_ok=True)

doc = fitz.open()
page = doc.new_page()
page.insert_text((72, 100), "Electricity bill. Amount due Rs 1,284.50. This page is protected.", fontsize=14)
doc.save(
    str(out / "password_protected.pdf"),
    encryption=fitz.PDF_ENCRYPT_AES_256,
    user_pw="secret",
    owner_pw="owner",
)
print("wrote", out / "password_protected.pdf")
