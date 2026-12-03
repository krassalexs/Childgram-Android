"""Configure this disposable GitHub runner checkout for the phone test build."""
import os
import re
from pathlib import Path

api_id = os.environ.get("TELEGRAM_API_ID", "")
api_hash = os.environ.get("TELEGRAM_API_HASH", "")
if not re.fullmatch(r"[1-9][0-9]{0,9}", api_id) or int(api_id) > 2147483647:
    raise SystemExit("Set TELEGRAM_API_ID in repository Actions secrets")
if not re.fullmatch(r"[0-9a-fA-F]{32}", api_hash):
    raise SystemExit("Set TELEGRAM_API_HASH in repository Actions secrets")

def replace(path, pattern, replacement, expected=1):
    source = path.read_text()
    changed, count = re.subn(pattern, replacement, source)
    if count != expected:
        raise SystemExit(f"Unexpected upstream configuration in {path}")
    path.write_text(changed)

config = Path("TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java")
replace(config, r"public static int APP_ID = \d+;", f"public static int APP_ID = {api_id};")
replace(config, r'public static String APP_HASH = "[^"]+";', f'public static String APP_HASH = "{api_hash}";')
replace(Path("TMessagesProj_App/build.gradle"), r'abiFilters "armeabi-v7a", "arm64-v8a", "x86", "x86_64"', 'abiFilters "arm64-v8a"', 2)
replace(Path("TMessagesProj/build.gradle"), r'(defaultConfig\s*\{)', r'\1\n        ndk { abiFilters "arm64-v8a" }')
