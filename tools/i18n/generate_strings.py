"""Генерирует app/src/main/res/values*/strings.xml из таблицы strings_table.py.

Запуск из корня репозитория: python3 tools/i18n/generate_strings.py
Правьте переводы только в strings_table.py, XML не редактируйте вручную.
Колонки ROWS: ключ, ru, en, de, uk, fr, es, kk.
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from strings_table import ROWS  # noqa: E402

BASE = os.path.normpath(os.path.join(HERE, "..", "..", "app", "src", "main", "res"))
# (папка ресурсов, индекс колонки в ROWS)
LANGS = [("values", 2), ("values-ru", 1), ("values-de", 3), ("values-uk", 4), ("values-fr", 5), ("values-es", 6), ("values-kk", 7)]


def esc(s):
    s = s.replace("\\", "\\\\").replace("\n", "\\n").replace("'", "\\'").replace('"', '\\"')
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def main():
    for folder, idx in LANGS:
        os.makedirs(os.path.join(BASE, folder), exist_ok=True)
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            '<!-- Строки приложения. Ключи одинаковы во всех языках; values/ — английский (по умолчанию). -->',
            "<resources>",
        ]
        for row in ROWS:
            lines.append(f'    <string name="{row[0]}">{esc(row[idx])}</string>')
        lines.append("</resources>")
        with open(os.path.join(BASE, folder, "strings.xml"), "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    print("written", len(ROWS), "keys x", len(LANGS), "files")


if __name__ == "__main__":
    main()
