#!/usr/bin/env bash
set -Eeuo pipefail

readonly SCRIPT_NAME=${0##*/}
readonly PACKAGE_NAME='im.majo.mikufans'
readonly BUILD_TOOLS_VERSION='37.0.0'
readonly STYLE_RESET=$'\033[0m'
readonly STYLE_TITLE=$'\033[1;36m'
readonly STYLE_ERROR=$'\033[1;31m'

project_root=
notes_file=
expected_signer=
work_dir=
output_dir=
output_created=false
offline=false
source_commit=
release_name=
version_code=
version_name=
tag=
apk_name=
tag_state=

usage() {
    cat <<EOF
Usage: $SCRIPT_NAME --notes FILE [--offline] [--signer-sha256 SHA256]
       $SCRIPT_NAME --help

Build a signed APK from a clean, non-shallow checkout and create a local tag.
The version name and tag use gradle.properties and the HEAD commit count.
FILE must contain reviewed Markdown release changes. Configure release signing
in keystore.properties or with the RELEASE_* environment variables; signing
files must be accessible inside /app in the hako container.

The expected certificate fingerprint is read from signing/release-cert.sha256,
or can be supplied with --signer-sha256. A mismatched signer is an error.
--offline uses the existing Gradle and Android SDK caches.
--project-root DIR selects a checkout when the script is run from elsewhere.

Outputs: <project-root>/dist/<tag>/
  mikufans_<tag>.apk  Signed Android APK
  LICENSE.txt         Project license
  SHA256SUMS          Checksums of the APK and license
  release-notes.md    Description to copy to the release page
  release-metadata.txt

The tag is local. Review the notes, push the tag, and upload the assets manually.
EOF
}

die() {
    if [[ -t 2 && -z ${NO_COLOR:-} ]]; then
        printf '%sError: %s%s\n' "$STYLE_ERROR" "$*" "$STYLE_RESET" >&2
    else
        printf 'Error: %s\n' "$*" >&2
    fi
    exit 1
}

title() {
    if [[ -t 1 && -z ${NO_COLOR:-} ]]; then
        printf '%s%s%s\n' "$STYLE_TITLE" "$*" "$STYLE_RESET"
    else
        printf '%s\n' "$*"
    fi
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || die "required command not found: $1"
}

cleanup() {
    local status=$?
    if [[ -n $work_dir && -d $work_dir ]]; then
        rm -r -- "$work_dir" || printf 'Warning: could not remove %s\n' "$work_dir" >&2
    fi
    if [[ $status -ne 0 && $output_created == true ]]; then
        printf 'Warning: inspect the incomplete output before retrying: %s\n' "$output_dir" >&2
    fi
}

parse_args() {
    while [[ $# -gt 0 ]]; do
        case "$1" in
        --notes)
            [[ $# -ge 2 && -z $notes_file && -n $2 ]] || die 'use --notes once with a file'
            notes_file=$2
            shift 2
            ;;
        --signer-sha256)
            [[ $# -ge 2 && -z $expected_signer && -n $2 ]] || die 'use --signer-sha256 once with a fingerprint'
            expected_signer=$2
            shift 2
            ;;
        --project-root)
            [[ $# -ge 2 && -z $project_root && -n $2 ]] || die 'use --project-root once with a directory'
            project_root=$2
            shift 2
            ;;
        --offline)
            offline=true
            shift
            ;;
        --help | -h)
            usage
            exit 0
            ;;
        *)
            die "unknown argument: $1"
            ;;
        esac
    done

    [[ -n $notes_file && -f $notes_file && -r $notes_file && -s $notes_file ]] ||
        die 'provide a readable, nonempty release notes file with --notes'
}

check_source_state() {
    local current_commit
    current_commit=$(git -C "$project_root" rev-parse --verify 'HEAD^{commit}') || die 'cannot read HEAD'
    [[ $current_commit == "$source_commit" ]] || die 'HEAD changed during the release'
    git -C "$project_root" status --porcelain=v1 --untracked-files=all -- . \
        ':(exclude)dist' ':(exclude)dist/**' >"$work_dir/git-status.txt" || die 'cannot inspect Git status'
    if [[ -s $work_dir/git-status.txt ]]; then
        printf 'Git working tree is not clean:\n' >&2
        cat <"$work_dir/git-status.txt" >&2
        die 'commit or resolve the listed changes before preparing a release'
    fi
}

check_local_tag() {
    local tagged_commit
    if git -C "$project_root" rev-parse --verify --quiet "refs/tags/$tag" >/dev/null; then
        tagged_commit=$(git -C "$project_root" rev-parse --verify "refs/tags/$tag^{commit}") ||
            die "tag does not point to a commit: $tag"
        [[ $tagged_commit == "$source_commit" ]] || die "tag already points to another commit: $tag"
        tag_state='already present'
    else
        tag_state='will be created'
    fi
}

prepare_release() {
    local script_dir git_root shallow tracked_dist
    script_dir=${BASH_SOURCE[0]%/*}
    [[ $script_dir != "${BASH_SOURCE[0]}" ]] || script_dir=.
    project_root=$(cd -- "${project_root:-$script_dir}" && pwd -P) || die 'invalid project root'
    git_root=$(git -C "$project_root" rev-parse --show-toplevel) || die 'project root must be a Git checkout'
    git_root=$(cd -- "$git_root" && pwd -P)
    [[ $project_root == "$git_root" ]] || die 'project root must be the Git checkout root'
    shallow=$(git -C "$project_root" rev-parse --is-shallow-repository)
    [[ $shallow == false ]] || die 'a full Git history is required for the version code'
    tracked_dist=$(git -C "$project_root" ls-files -- dist)
    [[ -z $tracked_dist ]] || die 'dist contains tracked files and cannot be used for release output'
    source_commit=$(git -C "$project_root" rev-parse --verify 'HEAD^{commit}') || die 'a committed HEAD is required'
    release_name=$(awk -F '=' '
        /^[[:space:]]*releaseName[[:space:]]*=/ {
            count++
            value = $2
            gsub(/^[[:space:]]+|[[:space:]]+$/, "", value)
        }
        END { if (count != 1) exit 1; print value }
    ' "$project_root/gradle.properties") || die 'gradle.properties must declare releaseName exactly once'
    [[ $release_name =~ ^[0-9]+\.[0-9]+\.[0-9]+([.-][A-Za-z0-9.]+)?$ ]] || die 'invalid releaseName'
    version_code=$(git -C "$project_root" rev-list --count "$source_commit")
    [[ $version_code =~ ^[1-9][0-9]*$ ]] || die 'invalid Git commit count'
    version_name="v${release_name}-${version_code}"
    tag=$version_name
    apk_name="mikufans_${version_name}.apk"
    git check-ref-format "refs/tags/$tag" || die 'invalid release tag'
    output_dir="$project_root/dist/$tag"
    [[ ! -L $project_root/dist ]] || die 'dist must not be a symlink'
    [[ ! -e $project_root/dist || -d $project_root/dist ]] || die 'dist is not a directory'
    [[ ! -e $output_dir && ! -L $output_dir ]] || die "output already exists: $output_dir"

    if [[ -z $expected_signer && -r $project_root/signing/release-cert.sha256 ]]; then
        IFS= read -r expected_signer <"$project_root/signing/release-cert.sha256" || die 'cannot read certificate fingerprint'
    fi
    expected_signer=${expected_signer//:/}
    expected_signer=${expected_signer,,}
    [[ $expected_signer =~ ^[0-9a-f]{64}$ ]] ||
        die 'provide the expected certificate SHA-256 with --signer-sha256 or signing/release-cert.sha256'
    [[ -x $project_root/hako ]] || die 'the hako build wrapper is missing or not executable'
    check_source_state
    check_local_tag
    printf 'Source: %s\nVersion: %s (code %s)\nLocal tag: %s (%s)\n' \
        "$source_commit" "$version_name" "$version_code" "$tag" "$tag_state"
}

build_release() {
    local -a gradle_args=(--no-daemon --no-build-cache --rerun-tasks)
    if [[ $offline == true ]]; then
        gradle_args+=(--offline)
    fi
    (cd -- "$project_root" && HAKO_FORWARD_RELEASE_SIGNING=true ./hako gradle "${gradle_args[@]}" :app:assembleRelease)
    [[ -f $project_root/app/release/$apk_name ]] || die "expected APK not found: app/release/$apk_name"
    cp -- "$project_root/app/release/$apk_name" "$work_dir/$apk_name"
}

verify_apk() {
    local container_apk="/app/app/release/$apk_name"
    local badging package_line signing_info actual_signers actual_signer listing
    badging=$(cd -- "$project_root" && ./hako bash -c \
        "exec \"\$ANDROID_HOME/build-tools/\$1/aapt\" dump badging \"\$2\"" _ "$BUILD_TOOLS_VERSION" "$container_apk") ||
        die 'cannot inspect APK manifest'
    package_line=${badging%%$'\n'*}
    [[ $package_line == *"name='$PACKAGE_NAME'"* && $package_line == *"versionCode='$version_code'"* &&
        $package_line == *"versionName='$version_name'"* ]] || die 'APK package or version does not match the release'
    [[ $badging == *"sdkVersion:'26'"* ]] || die 'APK minimum Android version is not API 26'
    signing_info=$(cd -- "$project_root" && ./hako bash -c \
        "exec \"\$ANDROID_HOME/build-tools/\$1/apksigner\" verify --verbose --print-certs \"\$2\"" \
        _ "$BUILD_TOOLS_VERSION" "$container_apk") || die 'APK signature verification failed'
    [[ $signing_info == *'Verified using v2 scheme (APK Signature Scheme v2): true'* ]] ||
        die 'APK does not have a verified v2 signature'
    [[ $'\n'$signing_info$'\n' == *$'\nNumber of signers: 1\n'* ]] || die 'APK does not have exactly one signer'
    actual_signers=$(printf '%s\n' "$signing_info" | awk '
        /certificate SHA-256 digest: / {
            sub(/^.*certificate SHA-256 digest: /, "")
            print tolower($0)
        }
    ')
    [[ -n $actual_signers ]] || die 'cannot read APK signer certificate'
    while IFS= read -r actual_signer; do
        [[ $actual_signer == "$expected_signer" ]] || die 'APK signer does not match the expected certificate'
    done <<<"$actual_signers"
    cmp -s -- "$project_root/app/release/$apk_name" "$work_dir/$apk_name" ||
        die 'APK changed while it was being verified'
    listing=$(unzip -Z1 "$work_dir/$apk_name") || die 'cannot list APK contents'
    [[ $'\n'$listing$'\n' == *$'\nAndroidManifest.xml\n'* &&
        $'\n'$listing$'\n' == *$'\nMETA-INF/xposed/java_init.list\n'* &&
        $'\n'$listing$'\n' == *$'\nMETA-INF/xposed/module.prop\n'* &&
        $'\n'$listing$'\n' == *$'\nMETA-INF/xposed/scope.list\n'* ]] || die 'APK is missing required module files'
    printf 'APK package, version, module files, v2 signature, and signer verified.\n'
}

write_release_files() {
    local checksum
    cp -- "$project_root/license" "$work_dir/LICENSE.txt"
    (cd -- "$work_dir" && sha256sum "$apk_name" LICENSE.txt >SHA256SUMS && sha256sum -c SHA256SUMS)
    IFS=' ' read -r checksum _ <"$work_dir/SHA256SUMS"
    {
        printf '# mikufans %s\n\n' "$version_name"
        cat <"$work_dir/changes.md"
        printf '\n\n## Compatibility and installation\n\n'
        printf '%s\n\n' 'Bilibili International 3.20.4 (com.bilibili.app.in); Android 8.0 (API 26) or later; libxposed API 102 or later.'
        printf '%s\n\n' 'Install the APK, enable the module for the target app in a compatible framework, and restart the target app. An existing installation must have the same signing certificate for an in-place update.'
        printf "## Release assets\n\n- \`%s\`\n- \`SHA256SUMS\`\n- \`LICENSE.txt\`\n\n" "$apk_name"
        printf "APK SHA-256: \`%s\`  \nSigning certificate SHA-256: \`%s\`  \nSource commit: \`%s\`\n" \
            "$checksum" "$expected_signer" "$source_commit"
    } >"$work_dir/release-notes.md"
    printf 'version=%s\nversion_code=%s\ntag=%s\nsource_commit=%s\npackage=%s\napk=%s\napk_sha256=%s\nsigner_sha256=%s\n' \
        "$version_name" "$version_code" "$tag" "$source_commit" "$PACKAGE_NAME" "$apk_name" "$checksum" "$expected_signer" \
        >"$work_dir/release-metadata.txt"
}

publish_local_files() {
    mkdir -p -- "$project_root/dist"
    mkdir -- "$output_dir" || die "cannot create output directory: $output_dir"
    output_created=true
    cp -- "$work_dir/$apk_name" "$work_dir/LICENSE.txt" "$work_dir/SHA256SUMS" \
        "$work_dir/release-notes.md" "$work_dir/release-metadata.txt" "$output_dir/"
    (cd -- "$output_dir" && sha256sum -c SHA256SUMS)
    check_source_state
    check_local_tag
    if [[ $tag_state == 'will be created' ]]; then
        git -C "$project_root" tag -a "$tag" -m "mikufans $version_name" "$source_commit" ||
            die "cannot create local tag $tag; release files remain at $output_dir"
        tag_state='created'
    fi
    output_created=false
}

print_release_info() {
    local remote repo
    title 'Release prepared locally'
    printf 'Tag: %s (%s)\nSource: %s\n' "$tag" "$tag_state" "$source_commit"
    printf 'Upload: %s\nUpload: %s\nUpload: %s\n' \
        "$output_dir/$apk_name" "$output_dir/SHA256SUMS" "$output_dir/LICENSE.txt"
    printf 'Release notes: %s\nMetadata: %s\n' "$output_dir/release-notes.md" "$output_dir/release-metadata.txt"
    if remote=$(git -C "$project_root" remote get-url origin 2>/dev/null); then
        case "$remote" in
        https://github.com/*) repo=${remote#https://github.com/} ;;
        git@github.com:*) repo=${remote#git@github.com:} ;;
        *) repo= ;;
        esac
        if [[ -n $repo ]]; then
            repo=${repo%.git}
            printf 'Release page: https://github.com/%s/releases/new\n' "$repo"
        fi
        printf 'Push the local tag when ready: git push origin %s\n' "$tag"
    fi
    printf '\n'
    cat <"$output_dir/release-notes.md"
}

main() {
    parse_args "$@"
    local dependency
    for dependency in awk cat cmp cp git mkdir mktemp rm sha256sum unzip; do
        require_command "$dependency"
    done
    work_dir=$(mktemp -d "${TMPDIR:-/tmp}/mikufans-release.XXXXXXXXXX")
    trap cleanup EXIT
    cp -- "$notes_file" "$work_dir/changes.md"
    title 'Checking source and version'
    prepare_release
    title 'Building release APK'
    build_release
    check_source_state
    title 'Verifying release APK'
    verify_apk
    check_source_state
    write_release_files
    publish_local_files
    print_release_info
}

main "$@"
