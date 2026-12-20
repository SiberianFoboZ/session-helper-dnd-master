#!/bin/bash
set -euo pipefail
exec 3<>/dev/tcp/127.0.0.1/8080
printf 'POST /internal/v1/rebuild HTTP/1.0\r\nContent-Length: 0\r\n\r\n' >&3
response=$(cat <&3)
echo "$response"
[[ "$response" == HTTP/*" 202 "* ]]
