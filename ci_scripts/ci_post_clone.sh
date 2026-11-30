#!/bin/sh
#
# ci_post_clone.sh: Xcode Cloud runs this right after cloning the repo.
#
# PointyClicky uses xcodegen and does NOT commit PointyClicky.xcodeproj (it's
# generated), so Xcode Cloud has nothing to build until we generate it here.
# It also stamps the cloud's build number, so every build is unique and
# increasing and nobody manages build numbers by hand.
#
set -e

echo "▸ PointyClicky ci_post_clone"

if ! command -v xcodegen >/dev/null 2>&1; then
  echo "Installing xcodegen via Homebrew…"
  brew install xcodegen
fi

cd "$CI_PRIMARY_REPOSITORY_PATH"

# CI_BUILD_NUMBER is unique and increasing per workflow. MARKETING_VERSION
# stays whatever /release set in project.yml.
if [ -n "$CI_BUILD_NUMBER" ]; then
  echo "Setting CURRENT_PROJECT_VERSION to $CI_BUILD_NUMBER"
  sed -i '' "s/CURRENT_PROJECT_VERSION: .*/CURRENT_PROJECT_VERSION: \"$CI_BUILD_NUMBER\"/" project.yml
fi

echo "Generating PointyClicky.xcodeproj…"
xcodegen generate
