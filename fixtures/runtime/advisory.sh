#!/bin/sh
set -eu
trivy sbom --offline-scan --skip-db-update --quiet --format json --output /tmp/advisories.json /target/bom.json
printf 'REVERSE_TRIVY_VERSION:'
trivy --version | head -n 1
printf 'REVERSE_DB_METADATA:'
cat /trivy-cache/db/metadata.json
printf '\nREVERSE_SBOM_METADATA:'
cat /target/bom.json
printf '\nREVERSE_DEPENDENCY_RESULT:'
cat /tmp/advisories.json
