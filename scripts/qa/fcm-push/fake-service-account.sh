#!/usr/bin/env bash
# Prints a Firebase service account whose token endpoint does not exist: push is on, every send fails
# and nothing leaves the host.
set -euo pipefail

key=$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null | awk '{printf "%s\\n", $0}')
cat <<JSON
{
  "type": "service_account",
  "project_id": "vanep-qa",
  "private_key_id": "qa",
  "private_key": "$key",
  "client_email": "push@vanep-qa.iam.gserviceaccount.com",
  "client_id": "1",
  "token_uri": "http://localhost:1/token"
}
JSON
