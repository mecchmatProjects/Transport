#!/bin/sh
# CLI: ./run.sh <command> [args], e.g. ./run.sh optimize data 2026-11-30
cd "$(dirname "$0")" && exec ./mvnw -q compile exec:java -Dexec.args="$*"
