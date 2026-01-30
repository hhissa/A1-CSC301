#!/bin/bash
set -e

# ============================================================
# Config
# ============================================================
SQLITE_JAR="./sqlite-jdbc-3.51.1.0.jar"
CONFIG="config.json"
COMPILED_DIR="./compiled"
WORKLOAD_PARSER="./workloadGen.py"

USER_CP="$COMPILED_DIR/UserService:$SQLITE_JAR"
PRODUCT_CP="$COMPILED_DIR/ProductService:$SQLITE_JAR"
ORDER_CP="$COMPILED_DIR/OrderService:$SQLITE_JAR"

# ============================================================
# Compile all services
# ============================================================
compile_all() {
  echo "Compiling all services..."
  rm -rf "$COMPILED_DIR"
  mkdir -p "$COMPILED_DIR"/{UserService,ProductService,OrderService}

  javac -cp "$SQLITE_JAR" -d "$COMPILED_DIR/UserService" src/UserService/*.java
  javac -cp "$SQLITE_JAR" -d "$COMPILED_DIR/ProductService" src/ProductService/*.java
  javac -cp "$SQLITE_JAR" -d "$COMPILED_DIR/OrderService" src/OrderService/*.java

  echo "Compilation complete."
}

# ============================================================
# Service launchers
# ============================================================
start_user() {
  echo "Starting UserService..."
  java -cp "$USER_CP" UserService "$CONFIG"
}

start_product() {
  echo "Starting ProductService..."
  java -cp "$PRODUCT_CP" ProductService "$CONFIG"
}

start_order() {
  echo "Starting OrderService..."
  java -cp "$ORDER_CP" OrderService "$CONFIG"
}

start_iscs() {
  echo "Starting ISCS..."
  python3 "$WORKLOAD_PARSER"
}

run_workload() {
  local workload="$1"
  if [ -z "$workload" ]; then
    echo "Error: workload file required with -w"
    exit 1
  fi
  echo "Running workload: $workload"
  python3 "$WORKLOAD_PARSER" "$workload"
}

# ============================================================
# Argument parsing
# ============================================================
if [ $# -eq 0 ]; then
  echo "Usage:"
  echo "  ./runme.sh -c"
  echo "  ./runme.sh -u"
  echo "  ./runme.sh -p"
  echo "  ./runme.sh -o"
  echo "  ./runme.sh -i"
  echo "  ./runme.sh -w workload.txt"
  exit 1
fi

while getopts "cupoiw:" opt; do
  case "$opt" in
  c) compile_all ;;
  u) start_user ;;
  p) start_product ;;
  o) start_order ;;
  i) start_iscs ;;
  w) run_workload "$OPTARG" ;;
  *)
    echo "Invalid option"
    exit 1
    ;;
  esac
done
