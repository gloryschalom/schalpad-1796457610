#!/data/data/com.termux/files/usr/bin/bash
# SchalPad : envoie le projet sur GitHub, attend le build, recupere l'APK
set -e
cd "$(dirname "$0")"

for p in git gh; do
  command -v $p >/dev/null 2>&1 || pkg install -y $p
done
if ! gh auth status >/dev/null 2>&1; then
  echo "Connecte-toi d'abord a GitHub avec : gh auth login"; exit 1
fi
gh auth setup-git

git init -q 2>/dev/null || true
git checkout -q -B main
git config user.name "Schal Tech"
git config user.email "schalpad@users.noreply.github.com"
git add -A
git commit -q -m "SchalPad" || true

if ! git remote get-url origin >/dev/null 2>&1; then
  gh repo create schalpad --public --source=. --remote=origin --push \
    || gh repo create "schalpad-$(date +%s)" --public --source=. --remote=origin --push
else
  git push -q -u origin main
fi

SHA=$(git rev-parse HEAD)
ID=""
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
  ID=$(gh run list --commit "$SHA" --limit 1 --json databaseId -q '.[0].databaseId' 2>/dev/null || true)
  [ -n "$ID" ] && break
  sleep 5
done
[ -n "$ID" ] || { echo "Aucun build trouve sur GitHub Actions."; exit 1; }

echo "Build en cours (environ 3 a 5 minutes)..."
if gh run watch "$ID" --exit-status >/dev/null; then
  rm -rf out
  gh run download "$ID" -n SchalPad -D out
  mkdir -p "$HOME/storage/downloads" 2>/dev/null || true
  if cp out/app-debug.apk "$HOME/storage/downloads/SchalPad.apk" 2>/dev/null; then
    echo "OK : APK dans Telechargements/SchalPad.apk"
  else
    echo "OK : APK dans $(pwd)/out/app-debug.apk (lance termux-setup-storage pour le copier dans Telechargements)"
  fi
else
  echo "ECHEC du build. Voici l'erreur a me coller :"
  gh run view "$ID" --log-failed | tail -60
  exit 1
fi
