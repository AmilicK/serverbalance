#!/usr/bin/env bash
# release.sh — автоматический релиз Server Balance.
# Использование: ./release.sh "описание изменений"
# Требуется: gh auth, git, gradle. MODRINTH_TOKEN в $HOME/.env (опционально).
set -euo pipefail

PROJECT_DIR="D:/mcmods/serverbalance"
DIST_DIR="D:/mcmods/dist"
GRADLEW="$PROJECT_DIR/gradlew"
GH_EXE="C:/Users/alk/tools/gh.exe"
MODRINTH_PROJECT="nI04Pmh8"
ENV_FILE="$HOME/.env"

cd "$PROJECT_DIR" || exit 1

# ------------------------------------------------------------------
# 0. Чистое рабочее дерево
# ------------------------------------------------------------------
if ! git diff --quiet || ! git diff --cached --quiet; then
    echo "ERROR: working tree is not clean."
    git status --short
    exit 1
fi

# ------------------------------------------------------------------
# 1. MODRINTH_TOKEN из .env (опционально)
# ------------------------------------------------------------------
MODRINTH_TOKEN=""
if [[ -f "$ENV_FILE" ]]; then
    # shellcheck disable=SC1090
    source "$ENV_FILE"
fi
MODRINTH_TOKEN="${MODRINTH_TOKEN:-${MODRINTH_API_KEY:-}}"
if [[ -z "$MODRINTH_TOKEN" ]]; then
    echo "WARNING: MODRINTH_TOKEN not found. Modrinth upload skipped."
fi

# ------------------------------------------------------------------
# 2. Bump patch-версии
# ------------------------------------------------------------------
CURRENT=$(grep '^mod_version=' "$PROJECT_DIR/gradle.properties" | cut -d= -f2)
MAJOR=$(echo "$CURRENT" | cut -d. -f1)
MINOR=$(echo "$CURRENT" | cut -d. -f2)
PATCH=$(echo "$CURRENT" | cut -d. -f3)
PATCH=$((PATCH + 1))
NEW_VERSION="$MAJOR.$MINOR.$PATCH"
RELEASE_NOTES="$DIST_DIR/changelog_$NEW_VERSION.md"

echo "Bumping version: $CURRENT -> $NEW_VERSION"

# ------------------------------------------------------------------
# 3. Запись в CHANGELOG.md
# ------------------------------------------------------------------
TODAY=$(date +%Y-%m-%d)
cat > "$RELEASE_NOTES" <<EOF
## [$NEW_VERSION] — $TODAY

### Добавлено
- $1

EOF

HEAD=$(head -6 "$PROJECT_DIR/CHANGELOG.md")
TAIL=$(tail -n +7 "$PROJECT_DIR/CHANGELOG.md")
{
    echo "$HEAD"
    echo ""
    cat "$RELEASE_NOTES"
    echo "$TAIL"
} > "$PROJECT_DIR/CHANGELOG.md.tmp"
mv "$PROJECT_DIR/CHANGELOG.md.tmp" "$PROJECT_DIR/CHANGELOG.md"

# ------------------------------------------------------------------
# 4. Bump mod_version + UpdateChecker + MOD_DESCRIPTION_RU.txt
# ------------------------------------------------------------------
sed -i "s/^mod_version=.*/mod_version=$NEW_VERSION/" "$PROJECT_DIR/gradle.properties"
sed -i "s/CURRENT_VERSION = \".*\"/CURRENT_VERSION = \"$NEW_VERSION\"/" \
    "$PROJECT_DIR/src/main/java/com/serverbalance/UpdateChecker.java"
sed -i "s/Версия мода: .*/Версия мода: $NEW_VERSION/" \
    "$PROJECT_DIR/MOD_DESCRIPTION_RU.txt"

# ------------------------------------------------------------------
# 5. Сборка
# ------------------------------------------------------------------
echo "Building $NEW_VERSION..."
"$GRADLEW" build --console=plain
JAR="$PROJECT_DIR/build/libs/serverbalance-$NEW_VERSION.jar"
if [[ ! -f "$JAR" ]]; then
    echo "ERROR: jar not found at $JAR"
    exit 1
fi

# ------------------------------------------------------------------
# 6. Git commit + push + GitHub release
# ------------------------------------------------------------------
cp "$JAR" "$DIST_DIR/serverbalance-$NEW_VERSION.jar"
cp "$PROJECT_DIR/MOD_DESCRIPTION_RU.txt" "$DIST_DIR/MOD_DESCRIPTION_RU.txt"

git add -A
git commit -m "Release $NEW_VERSION: $1"
git push origin main

"$GH_EXE" release create "v$NEW_VERSION" \
    --title "Server Balance $NEW_VERSION" \
    --notes-file "$RELEASE_NOTES" \
    "$JAR"

echo "GitHub release: https://github.com/AmilicK/serverbalance/releases/tag/v$NEW_VERSION"

# ------------------------------------------------------------------
# 7. Modrinth (ручная загрузка, если нет токена; автоматическая — если есть)
# ------------------------------------------------------------------
if [[ -n "$MODRINTH_TOKEN" ]]; then
    echo "Uploading to Modrinth ($MODRINTH_PROJECT)..."
    CHANGELOG_BODY=$(sed -n '/^## \['"$NEW_VERSION"'\]/,/^## \[/p' "$PROJECT_DIR/CHANGELOG.md" | head -n -1)
    JSON_FILE="$DIST_DIR/mr_upload.json"
    python3 - "$JSON_FILE" "$MODRINTH_PROJECT" "$NEW_VERSION" "$CHANGELOG_BODY" <<'PYEOF'
import json, sys
json_file, project_id, version_number, changelog = sys.argv[1:5]
data = {
    "project_id": project_id,
    "version_number": version_number,
    "game_versions": ["26.4.1"],
    "loaders": ["neoforge"],
    "version_type": "release",
    "featured": False,
    "file_parts": ["file"],
    "changelog": changelog,
    "version_title": f"Server Balance {version_number}",
    "dependencies": []
}
with open(json_file, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)
PYEOF
    curl -s -o /dev/null -w "%{http_code}" -X POST "https://api.modrinth.com/v3/version" \
        -H "Authorization: Bearer $MODRINTH_TOKEN" \
        -F "data=<$JSON_FILE" \
        -F "file=@$JAR"
    echo ""
    echo "Modrinth upload done (check status manually if not 200)."
else
    echo "Skipping Modrinth upload. To upload manually:"
    echo "  curl -X POST https://api.modrinth.com/v3/version -H \"Authorization: Bearer <token>\" -F data=<json> -F file=@$JAR"
fi

echo ""
echo "=== Release $NEW_VERSION complete ==="
echo "Jar: $DIST_DIR/serverbalance-$NEW_VERSION.jar"
echo "GitHub: https://github.com/AmilicK/serverbalance/releases/tag/v$NEW_VERSION"