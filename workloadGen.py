
#!/usr/bin/env python3

import sys
import json
import requests
import shlex

TIMEOUT = 5
CONFIG_FILE = "config.json"

# ============================================================
# Load config.json and build base URLs
# ============================================================

try:
    with open(CONFIG_FILE) as f:
        CONFIG = json.load(f)
except Exception as e:
    print(f"Failed to read config.json: {e}")
    sys.exit(1)

BASE_URLS = {
    "USER": f"http://{CONFIG['UserService']['ip']}:{CONFIG['UserService']['port']}",
    "PRODUCT": f"http://{CONFIG['ProductService']['ip']}:{CONFIG['ProductService']['port']}",
    "ORDER": f"http://{CONFIG['OrderService']['ip']}:{CONFIG['OrderService']['port']}",
}

# ============================================================
# HTTP helper
# ============================================================

def send_request(entity, method, path, json_data=None):
    url = f"{BASE_URLS[entity]}{path}"
    try:
        resp = requests.request(method=method, url=url, json=json_data, timeout=TIMEOUT)
    except requests.RequestException as e:
        print(f"HTTP ERROR: {e}")
        return

    if resp.content:
        try:
            print(resp.status_code, resp.json())
        except Exception:
            print(resp.status_code, resp.text)
    else:
        print(resp.status_code)

# ============================================================
# Parsing helpers
# ============================================================

def parse_line(line):
    line = line.strip()
    if not line or line.startswith("#"):
        return None
    tokens = shlex.split(line)
    return {
        "entity": tokens[0],
        "action": tokens[1],
        "args": tokens[2:]
    }

def safe_int(v):
    try:
        return int(v)
    except Exception:
        return None

def safe_float(v):
    try:
        return float(v)
    except Exception:
        return None

def parse_kv(args):
    out = {}
    for a in args:
        if ":" in a:
            k, v = a.split(":", 1)
            out[k] = v
    return out

# ============================================================
# USER handlers
# ============================================================

def user_create(args):
    payload = {
        "command": "create",
        "id": safe_int(args[0]) if len(args) > 0 else None,
        "username": args[1] if len(args) > 1 else None,
        "email": args[2] if len(args) > 2 else None,
        "password": args[3] if len(args) > 3 else None,
    }
    send_request("USER", "POST", "/user", json_data=payload)

def user_get(args):
    uid = args[0] if args else ""
    send_request("USER", "GET", f"/user/{uid}")

def user_update(args):
    kv = parse_kv(args[1:]) if len(args) > 1 else {}
    payload = {
        "command": "update",
        "id": safe_int(args[0]) if args else None,
        "username": kv.get("username"),
        "email": kv.get("email"),
        "password": kv.get("password"),
    }
    send_request("USER", "POST", "/user", json_data=payload)

def user_delete(args):
    payload = {
        "command": "delete",
        "id": safe_int(args[0]) if len(args) > 0 else None,
        "username": args[1] if len(args) > 1 else None,
        "email": args[2] if len(args) > 2 else None,
        "password": args[3] if len(args) > 3 else None,
    }
    send_request("USER", "POST", "/user", json_data=payload)

USER_ACTIONS = {
    "create": user_create,
    "get": user_get,
    "update": user_update,
    "delete": user_delete,
}

# ============================================================
# PRODUCT handlers
# ============================================================

def product_create(args):
    payload = {
        "command": "create",
        "id": safe_int(args[0]) if len(args) > 0 else None,
        "name": args[1] if len(args) > 1 else None,
        "description": args[2] if len(args) > 2 else None,
        "price": safe_float(args[3]) if len(args) > 3 else None,
        "quantity": safe_int(args[4]) if len(args) > 4 else None,
    }
    send_request("PRODUCT", "POST", "/product", json_data=payload)

def product_info(args):
    pid = args[0] if args else ""
    send_request("PRODUCT", "GET", f"/product/{pid}")

def product_update(args):
    kv = parse_kv(args[1:]) if len(args) > 1 else {}
    payload = {
        "command": "update",
        "id": safe_int(args[0]) if args else None,
        "name": kv.get("name"),
        "description": kv.get("description"),
        "price": safe_float(kv["price"]) if "price" in kv else None,
        "quantity": safe_int(kv["quantity"]) if "quantity" in kv else None,
    }
    send_request("PRODUCT", "POST", "/product", json_data=payload)

def product_delete(args):
    payload = {
        "command": "delete",
        "id": safe_int(args[0]) if len(args) > 0 else None,
        "name": args[1] if len(args) > 1 else None,
        "price": safe_float(args[2]) if len(args) > 2 else None,
        "quantity": safe_int(args[3]) if len(args) > 3 else None,
    }
    send_request("PRODUCT", "POST", "/product", json_data=payload)

PRODUCT_ACTIONS = {
    "create": product_create,
    "info": product_info,
    "update": product_update,
    "delete": product_delete,
}

# ============================================================
# ORDER handlers
# ============================================================

def order_place(args):
    payload = {
        "command": "place order",
        "product_id": safe_int(args[0]) if len(args) > 0 else None,
        "user_id": safe_int(args[1]) if len(args) > 1 else None,
        "quantity": safe_int(args[2]) if len(args) > 2 else None,
    }
    send_request("ORDER", "POST", "/order", json_data=payload)

ORDER_ACTIONS = {
    "place": order_place
}

# ============================================================
# Dispatcher
# ============================================================

def dispatch(cmd):
    entity = cmd["entity"]
    action = cmd["action"]
    args = cmd["args"]

    if entity == "USER":
        USER_ACTIONS[action](args)
    elif entity == "PRODUCT":
        PRODUCT_ACTIONS[action](args)
    elif entity == "ORDER":
        ORDER_ACTIONS[action](args)
    else:
        raise ValueError(f"Unknown entity: {entity}")

# ============================================================
# Entry point
# ============================================================

def main(filename):
    with open(filename) as f:
        for lineno, line in enumerate(f, 1):
            try:
                cmd = parse_line(line)
                if cmd:
                    dispatch(cmd)
            except Exception as e:
                print(f"ERROR line {lineno}: {e}")

if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: python workload.py <workload.txt>")
        sys.exit(1)
    main(sys.argv[1])

