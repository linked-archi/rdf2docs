#!/usr/bin/env bash
# Makes a release of rdf2docs: dates the changelog, sets the version and names it in the docs, builds and tests at
# it, then commits and tags it. The tag, pushed, starts .github/workflows/release.yml, which publishes the jar, the
# image and the demo site.
#
# Usage: scripts/release.sh <version> [--dry-run] [--push] [--skip-build]
#
#   scripts/release.sh 0.2.0 --dry-run   what it would change and do; changes nothing
#   scripts/release.sh 0.2.0             makes the release commit and its tag here, and says how to push them
#   scripts/release.sh 0.2.0 --push      ... then pushes main, waits for CI to pass on it, and pushes the tag
#   --skip-build                         leaves the build and the tests to CI
#   --help                               this, and the steps by hand below, without their comment marks
#
# It stops at the first problem it finds, and until the build has passed it has changed nothing: it makes its edits
# aside and writes them then. A dry run lists every problem instead. Should CI fail on the main it pushed, it pushes
# no tag. Run with --push after a run without it, it pushes the tag that run made. Waiting for CI, it asks GitHub's
# API, which answers 60 requests an hour without a token; GH_TOKEN, if set, raises that.
#
# ── By hand ──
#
# The same release, a command at a time, in bash, from the repository's root. Each step is the part of the script
# with its number. A comment after a command says what it should print.
#
#  1. The version, and the repository: HEAD is main, nothing is uncommitted, nothing on origin is missing here, the
#     tag is not taken, and the last release comes before the version.
#
#       V=0.1.1
#       git fetch --tags origin main
#       git branch --show-current                      # main
#       git status --short                             # nothing
#       git rev-list --count HEAD..origin/main         # 0
#       git tag --list "v$V"                           # nothing
#       git ls-remote --tags origin "refs/tags/v$V"    # nothing
#       LAST=$(git tag --list 'v*' --sort=-v:refname | head -1 | sed 's/^v//'); echo "$LAST"   # before $V
#       MINOR=${V%.*} LAST_MINOR=${LAST%.*}
#
#  2. The changelog: "## Unreleased" becomes "## <version> — <today>".
#
#       sed -i.bak "s/^## Unreleased\$/## $V — $(date +%Y-%m-%d)/" CHANGELOG.md && rm CHANGELOG.md.bak
#
#  3. The version in gradle.properties.
#
#       sed -i.bak "s/^version=.*/version=$V/" gradle.properties && rm gradle.properties.bak
#
#  4. The docs and the CI templates: the last release's version becomes this one. At a new minor or major version,
#     the second command moves the image tag the templates run, :<major>.<minor>, as well; at a patch it changes
#     nothing. A version is replaced only whole: 0.5.1 is not the start of 0.5.11. Then look at what changed.
#
#       FILES=(README.md ci/README.md ci/github/rdf2docs.yml ci/gitlab/rdf2docs.gitlab-ci.yml
#         docs/00-cli.md docs/03-devops.md)
#       export V LAST MINOR LAST_MINOR
#       perl -pi -e 's/(?<![\d.])\Q$ENV{LAST}\E(?!\.?\d)/$ENV{V}/g' "${FILES[@]}"
#       perl -pi -e 's/(?<![\d.])\Q$ENV{LAST_MINOR}\E(?!\.?\d)/$ENV{MINOR}/g' "${FILES[@]}"
#       git diff
#
#  5. The build and the tests at the version, which need Java 25, and the version in the jar's manifest, the one
#     --version prints: it must be $V. Skip this step to leave it to CI, as --skip-build does. Should it fail,
#     git restore . undoes steps 2 to 4.
#
#       ./gradlew -Pversion="$V" clean test shadowJar
#       unzip -p "build/libs/rdf2docs-$V-all.jar" META-INF/MANIFEST.MF | grep Implementation-Version
#
#  6. The commit and its tag. Until they are pushed, git tag -d "v$V" && git reset --hard HEAD~1 undoes them.
#
#       git add CHANGELOG.md gradle.properties "${FILES[@]}"
#       git commit -m "rdf2docs $V"
#       git tag -a "v$V" -m "rdf2docs $V"
#
#  7. Pushing: main, then, once CI has passed on it, the tag, which starts the release workflow. Run the curl again
#     until it prints "completed" and "success", a couple of minutes after the push, or watch the run at
#     https://github.com/linked-archi/rdf2docs/actions/workflows/ci.yml. Should CI fail, push no tag: fix main,
#     move the tag to the fix (git tag -d "v$V", then step 6's git tag), and push again.
#
#       git push origin main
#       RUNS=https://api.github.com/repos/linked-archi/rdf2docs/actions/workflows/ci.yml/runs
#       curl -fsS "$RUNS?head_sha=$(git rev-parse HEAD)&per_page=1" | grep -E '"(status|conclusion)"'
#       git push origin "v$V"
set -euo pipefail
# This file, by its absolute path, taken before the directory changes: it may be started from any folder.
case $0 in /*) SELF=$0 ;; *) SELF=$PWD/$0 ;; esac
cd "$(dirname "$SELF")/.."

BRANCH=main
# The files that name the release: the jar, the image's tags, the examples. Not CHANGELOG.md: its versions are
# history. Step 4 by hand, above, lists the same files.
VERSIONED=(README.md ci/README.md ci/github/rdf2docs.yml ci/gitlab/rdf2docs.gitlab-ci.yml docs/00-cli.md
  docs/03-devops.md)
CI_WORKFLOW=ci.yml
CI_POLL=30       # seconds between two looks at the CI run
CI_TIMEOUT=1800  # seconds to wait for it

# The comments above without their marks: all of them for --help, the usage alone when the version is missing.
usage() {
  awk -v all="${1:-}" 'NR > 1 { if (!/^#/ || (all == "" && /^# ── By hand/)) exit; sub(/^# ?/, ""); print }' "$SELF"
}
die() { echo "release: $*" >&2; exit 1; }
step() { echo "▸ $*"; }
note() { echo "  $*"; }

DRY_RUN=false PUSH=false SKIP_BUILD=false VERSION=''
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=true ;;
    --push) PUSH=true ;;
    --skip-build) SKIP_BUILD=true ;;
    -h | --help) usage all; exit 0 ;;
    -*) die "no option $arg (--help lists them)" ;;
    *) [ -z "$VERSION" ] || die "one version, not $VERSION and $arg"; VERSION=${arg#v} ;;
  esac
done
[ -n "$VERSION" ] || { usage >&2; exit 2; }
semver='^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$'
[[ $VERSION =~ $semver ]] || die "a version is <major>.<minor>.<patch>, such as 0.2.0, not $VERSION"
TAG=v$VERSION
MINOR=${VERSION%.*}
TODAY=$(date +%Y-%m-%d)

# A reason not to release. It stops a release; a dry run lists every one and goes on.
problems=0
problem() {
  $DRY_RUN || die "$*"
  echo "  ✗ $*" >&2
  problems=$((problems + 1))
}

newer() {  # newer <a> <b>: version a comes after version b
  local a b i
  IFS=. read -r -a a <<< "$1"
  IFS=. read -r -a b <<< "$2"
  for i in 0 1 2; do
    if [ "${a[i]}" -gt "${b[i]}" ]; then return 0; fi
    if [ "${a[i]}" -lt "${b[i]}" ]; then return 1; fi
  done
  return 1
}

# ── The edits, made in a staging directory: shown, then copied over once the build has passed ──

STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
CHANGED=()
nchanged=0
stage() {  # stage <file> <command...>: what the command makes of the file is its new content, if it differs
  local file=$1
  shift
  mkdir -p "$STAGE/$(dirname "$file")"
  "$@" < "$file" > "$STAGE/$file"
  if ! cmp -s "$file" "$STAGE/$file"; then
    CHANGED+=("$file")
    nchanged=$((nchanged + 1))
  fi
}

date_unreleased() {  # the changelog, its first "## Unreleased" heading this version's
  awk -v heading="## $VERSION — $TODAY" '!done && /^## Unreleased[ \t]*$/ { print heading; done = 1; next } { print }'
}

set_version() { awk -v version="$VERSION" '/^version=/ { print "version=" version; next } { print }'; }

# swap_versions "<from...>" <to> ["<from minor...>" <to minor>]: each version token in the first list becomes <to>,
# and then each in the third <to minor>. A token is not part of a longer number: 0.1 is neither 10.1, 0.10 nor the
# start of 0.1.0.
swap_versions() {
  awk -v froms="$1" -v to="$2" -v mfroms="${3:-}" -v mto="${4:-}" '
    BEGIN { nf = split(froms, f, " "); nm = split(mfroms, m, " ") }
    function swap(s, a, b,    out, i, n, before, after) {
      out = ""
      n = length(a)
      while ((i = index(s, a)) > 0) {
        before = (i > 1) ? substr(s, i - 1, 1) : substr(out, length(out), 1)
        after = substr(s, i + n, 2)
        if (before ~ /[0-9.]/ || after ~ /^[0-9]/ || after ~ /^\.[0-9]/) out = out substr(s, 1, i + n - 1)
        else out = out substr(s, 1, i - 1) b
        s = substr(s, i + n)
      }
      return out s
    }
    {
      line = $0
      for (k = 1; k <= nf; k++) line = swap(line, f[k], to)
      for (k = 1; k <= nm; k++) line = swap(line, m[k], mto)
      print line
    }'
}

# ── CI on GitHub ──

ci_run() {  # ci_run <commit>: GitHub's account of the newest CI run on the commit, as JSON
  local token=${GH_TOKEN:-${GITHUB_TOKEN:-}} auth
  auth=()
  [ -z "$token" ] || auth=(-H "Authorization: Bearer $token")
  curl -fsS ${auth[@]+"${auth[@]}"} -H 'Accept: application/vnd.github+json' \
    "https://api.github.com/repos/$REPO/actions/workflows/$CI_WORKFLOW/runs?head_sha=$1&per_page=1"
}

json_field() {  # json_field <name>: the first value of that name in the JSON read, a string or null
  { grep -oE "\"$1\": *(\"[^\"]*\"|null)" || true; } | sed -n '1{s/^[^:]*: *//;s/"//g;p;}'
}

wait_for_ci() {  # wait_for_ci <commit>: returns once CI has passed on the commit; stops the release otherwise
  local sha=$1 waited=0 misses=0 seen='' run status conclusion url
  while :; do
    if run=$(ci_run "$sha" 2> /dev/null); then
      misses=0
      status=$(json_field status <<< "$run")
      conclusion=$(json_field conclusion <<< "$run")
      url=$(json_field html_url <<< "$run")
      if [ "$status" = completed ]; then
        [ "$conclusion" = success ] ||
          die "CI on $sha: $conclusion, $url. $TAG is not pushed. Once main is fixed: git tag -d $TAG, and release again"
        note "passed: $url"
        return 0
      fi
      [ "${status:-not started}" = "$seen" ] || note "${status:-not started}${url:+: $url}"
      seen=${status:-not started}
    else
      misses=$((misses + 1))
      [ "$misses" -lt 5 ] ||
        die "GitHub's API does not answer, or its rate limit is spent (GH_TOKEN raises it). Once CI passes: git push origin $TAG"
    fi
    [ "$waited" -lt "$CI_TIMEOUT" ] ||
      die "CI has not finished in $((CI_TIMEOUT / 60)) minutes. Once it passes: git push origin $TAG"
    sleep "$CI_POLL"
    waited=$((waited + CI_POLL))
  done
}

# ── 1. The repository, the version and its tag ──

step "The repository"
# Its own repository: were rdf2docs's .git missing, git would find a repository around it, and release that.
[ "$(git rev-parse --show-toplevel 2> /dev/null)" = "$(pwd -P)" ] || die "$(pwd -P) is not a git repository's root"
START=$(git rev-parse HEAD)
ORIGIN=$(git remote get-url origin 2> /dev/null) || die "the repository has no remote origin"
REPO=$(sed -E 's#.*github\.com[:/]##; s#/+$##; s#\.git$##' <<< "$ORIGIN")
repo_name='^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$'
[[ $REPO =~ $repo_name ]] || REPO=

branch=$(git rev-parse --abbrev-ref HEAD)
[ "$branch" = "$BRANCH" ] || problem "HEAD is $branch, not $BRANCH"
if [ -n "$(git status --porcelain)" ]; then
  git status --short >&2
  problem "the working tree has changes: commit or stash them first"
fi
if git fetch --quiet --tags origin "$BRANCH"; then
  behind=$(git rev-list --count "HEAD..origin/$BRANCH")
  [ "$behind" -eq 0 ] || problem "HEAD is $behind commit(s) behind origin/$BRANCH: pull first"
  ahead=$(git rev-list --count "origin/$BRANCH..HEAD")
  [ "$ahead" -eq 0 ] || note "$ahead commit(s) not on origin yet, which the release includes"
else
  problem "could not fetch $BRANCH and the tags from origin"
fi

RESUME=false
if git ls-remote --exit-code --tags origin "refs/tags/$TAG" > /dev/null 2>&1; then
  problem "$TAG is on origin already: $VERSION is released"
elif git rev-parse -q --verify "refs/tags/$TAG" > /dev/null; then
  if [ "$(git rev-parse "$TAG^{commit}")" = "$START" ]; then
    RESUME=true
    note "$TAG is on HEAD already, made by an earlier run: it is pushed as it is"
  else
    problem "$TAG is on $(git rev-parse --short "$TAG^{commit}") already, not on HEAD (git tag -d $TAG, if it is a leftover)"
  fi
fi

LAST=$(git tag --list 'v*' --sort=-v:refname |
  awk -v tag="$TAG" '!found && /^v[0-9]+\.[0-9]+\.[0-9]+$/ && $0 != tag { print substr($0, 2); found = 1 }')
if [ -z "$LAST" ]; then
  note "the first release"
elif newer "$VERSION" "$LAST"; then
  note "the last release is $LAST"
else
  problem "$VERSION is not newer than the last release, $LAST"
fi

if $PUSH; then
  [ -n "$REPO" ] || problem "--push waits for CI on GitHub, and origin ($ORIGIN) is not on GitHub"
  command -v curl > /dev/null || problem "--push needs curl, to ask GitHub's API about CI"
fi
if ! $SKIP_BUILD && ! $RESUME; then
  command -v unzip > /dev/null || problem "reading the jar's version needs unzip (or --skip-build)"
fi

# ── 2. The changelog ──

step "CHANGELOG.md"
heading=$(awk -v h="## $VERSION — " 'index($0, h) == 1 { print; exit }' CHANGELOG.md)
entries=$(awk '/^## / { if (inside) exit; if ($0 ~ /^## Unreleased[ \t]*$/) inside = found = 1; next }
  inside && NF { n++ }
  END { print (found ? n + 0 : -1) }' CHANGELOG.md)
if [ -n "$heading" ]; then
  [ "$entries" -le 0 ] || problem "it has a heading for $VERSION and entries under ## Unreleased too: merge them"
  note "keeps its heading: $heading"
elif [ "$entries" -gt 0 ]; then
  stage CHANGELOG.md date_unreleased
  note "## Unreleased becomes ## $VERSION — $TODAY"
elif [ "$entries" -eq 0 ]; then
  problem "it has nothing under ## Unreleased: say what $VERSION changes"
else
  problem "it has no ## Unreleased section, and no heading for $VERSION"
fi

# ── 3. The version ──

step "gradle.properties"
was=$(awk -F= '$1 == "version" { print substr($0, 9); exit }' gradle.properties)
[ -n "$was" ] || die "gradle.properties has no version= line"
if [ "$was" = "$VERSION" ]; then
  note "version=$VERSION already"
else
  stage gradle.properties set_version
  note "version=$was becomes version=$VERSION"
fi

# ── 4. The docs and CI templates that name the release ──

step "The docs and CI templates"
# They name the last release, and gradle.properties' version too when a release commit was made but not
# published, such as one whose CI failed.
olds='' old_minors=''
for v in "$LAST" "$was"; do
  if [[ $v =~ $semver ]] && [ "$v" != "$VERSION" ] && [[ " $olds " != *" $v "* ]]; then
    olds="${olds:+$olds }$v"
    if [ "${v%.*}" != "$MINOR" ] && [[ " $old_minors " != *" ${v%.*} "* ]]; then
      old_minors="${old_minors:+$old_minors }${v%.*}"
    fi
  fi
done
if [ -z "$olds" ]; then
  note "unchanged: they name no other version"
else
  for f in "${VERSIONED[@]}"; do stage "$f" swap_versions "$olds" "$VERSION" "$old_minors" "$MINOR"; done
  if [ -z "$old_minors" ]; then
    note "$olds becomes $VERSION. A patch: the CI templates keep :$MINOR, which then pulls $VERSION"
  else
    note "$olds becomes $VERSION, and $old_minors becomes $MINOR: the CI templates run :$MINOR"
  fi
fi

if $RESUME && [ "$nchanged" -gt 0 ]; then
  problem "$TAG is on HEAD, but HEAD is not the whole release: ${CHANGED[*]} would change"
fi
if [ "$nchanged" -gt 0 ]; then
  step "The changes"
  for f in "${CHANGED[@]}"; do diff -u -L "a/$f" -L "b/$f" "$f" "$STAGE/$f" || true; done
fi

# ── 5. The build, before anything is written: a failed build leaves the tree as it was ──

step "Building and testing $VERSION"
JAR=build/libs/rdf2docs-$VERSION-all.jar
if $RESUME; then
  note "not again: $TAG was made by an earlier run"
elif $SKIP_BUILD; then
  note "skipped (--skip-build): CI builds and tests the release commit"
elif $DRY_RUN; then
  note "would run ./gradlew -Pversion=$VERSION clean test shadowJar, and read $JAR's version"
else
  ./gradlew --quiet -Pversion="$VERSION" clean test shadowJar ||
    die "the build failed, and nothing is changed. It needs Java 25 (docs/03-devops.md); --skip-build leaves it to CI"
  [ -f "$JAR" ] || die "the build made no $JAR"
  built=$(unzip -p "$JAR" META-INF/MANIFEST.MF | tr -d '\r' |
    awk -F': ' '$1 == "Implementation-Version" { print $2 }' || true)
  [ "$built" = "$VERSION" ] || die "$JAR says it is ${built:-no version}, not $VERSION"
  note "$JAR is rdf2docs $built"
fi

# ── 6. The commit and the tag ──

step "Committing and tagging"
if $RESUME; then
  note "$TAG is on $(git log -1 --format='%h %s')"
elif $DRY_RUN; then
  if [ "$nchanged" -gt 0 ]; then note "would commit \"rdf2docs $VERSION\" and tag it $TAG"; else note "would tag HEAD $TAG"; fi
else
  if [ "$nchanged" -gt 0 ]; then
    for f in "${CHANGED[@]}"; do cp "$STAGE/$f" "$f"; done
    git add -- "${CHANGED[@]}"
    git commit --quiet -m "rdf2docs $VERSION"
  fi
  git tag -a "$TAG" -m "rdf2docs $VERSION"
  note "$TAG is on $(git log -1 --format='%h %s')"
fi

# ── 7. Pushing ──

step "Pushing"
if $DRY_RUN; then
  if $PUSH; then note "would push $BRANCH, wait for CI to pass on it, and push $TAG"; else note "not without --push"; fi
  echo
  if [ "$problems" -gt 0 ]; then
    echo "Dry run, nothing changed. The $problems problem(s) above would stop the release."
    exit 1
  fi
  echo "Dry run, nothing changed. The release would go through."
  exit 0
fi
if ! $PUSH; then
  note "nothing is pushed. To publish $TAG: scripts/release.sh $VERSION --push"
  note "or by hand: push $BRANCH, and once CI passes on it${REPO:+ (https://github.com/$REPO/actions/workflows/$CI_WORKFLOW)}, push $TAG"
  if ! $RESUME; then
    if [ "$(git rev-parse HEAD)" != "$START" ]; then
      note "to undo it instead: git tag -d $TAG && git reset --hard $(git rev-parse --short "$START")"
    else
      note "to undo it instead: git tag -d $TAG"
    fi
  fi
  exit 0
fi
git push origin "$BRANCH"
step "Waiting for CI on $(git rev-parse --short HEAD)"
wait_for_ci "$(git rev-parse HEAD)"
git push origin "$TAG"
echo
echo "$TAG is pushed. The release workflow publishes it in a few minutes:"
note "https://github.com/$REPO/actions/workflows/release.yml"
note "https://github.com/$REPO/releases/tag/$TAG"
note "ghcr.io/$REPO:$VERSION"
