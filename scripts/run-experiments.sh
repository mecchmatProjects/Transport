#!/bin/sh
# Використання: scripts/run-experiments.sh [кількість seed] [файл CSV]
set -e
mvn -B -q compile
java -cp target/classes transport.optimization.ExperimentRunner "${1:-5}" "${2:-target/experiments.csv}"
