#!/usr/bin/env python3

import sys
import json
import requests

BASE_URL = "http://127.0.0.1:15000"
TIMEOUT = 5


# ============================================================
# HTTP helper
# ============================================================

def send_request(method, path, json_body=None):
    try:
        resp = requests.request(
            method=method,
            url=f"{BASE_URL}{path}",
            json=json_body,
            timeout=TIMEOUT,
        )
    except requests.RequestException as e:
        print(f"HTTP ERROR: {e}")
        return

    print(resp.status_code)

    if resp.content:
        try:
            print(resp.json())
        except Exception:
            print(resp.text)
# ============================================================
# USER handlers
# ============================================================

def user_create(cmd):
    send_request(
        "POST",
        "/user",
        json_body={
            "command": "create",
            "id": cmd["id"],
            "username": cmd["username"],
            "email": cmd["email"],
            "password": cmd["password"],
        },
    )


def user_update(cmd):
    payload = {
        "command": "update",
        "id": cmd["id"],
    }
    for k in ("username", "email", "password"):
        if k in cmd:
            payload[k] = cmd[k]

    send_request("POST", "/user", json_body=payload)


def user_delete(cmd):
    send_request(
        "POST",
        "/user",
        json_body={
            "command": "delete",
            "id": cmd["id"],
            "username": cmd["username"],
            "email": cmd["email"],
            "password": cmd["password"],
        },
    )


def user_get(cmd):
    send_request("GET", f"/user/{cmd['id']}")


USER_ACTIONS = {
    "create": user_create,
    "update": user_update,
    "delete": user_delete,
    "get": user_get,
}


# ============================================================
# PRODUCT handlers
# ============================================================


def product_create(cmd):
    send_request(
        "POST",
        "/product",
        json_body={
            "command": "create",
            "id": cmd.get("id"),
            "name": cmd.get("name"),
            "description": cmd.get("description"),
            "price": float(cmd["price"]) if "price" in cmd else None,
            "quantity": int(cmd["quantity"]) if "quantity" in cmd else None,
        },
    )

def product_update(cmd):
    payload = {
        "command": "update",
        "id": cmd.get("id"),
        "name": cmd.get("name"),
        "description": cmd.get("description"),
        "price": float(cmd["price"]) if "price" in cmd else None,
        "quantity": int(cmd["quantity"]) if "quantity" in cmd else None,
    }

    send_request("POST", "/product", json_body=payload)

def product_delete(cmd):
    send_request(
        "POST",
        "/product",
        json_body={
            "command": "delete",
            "id": cmd.get("id"),
            "name": cmd.get("name"),
            "price": float(cmd["price"]) if "price" in cmd else None,
            "quantity": int(cmd["quantity"]) if "quantity" in cmd else None,
        },
    )

def product_info(cmd):
    send_request("GET", f"/product/{cmd['id']}")


PRODUCT_ACTIONS = {
    "create": product_create,
    "update": product_update,
    "delete": product_delete,
    "info": product_info,
}


# ============================================================
# ORDER handlers
# ============================================================

def order_place(cmd):
    send_request(
        "POST",
        "/order",
        json_body={
            "command": "place order",
            "user_id": cmd["user_id"],
            "product_id": cmd["product_id"],
            "quantity": cmd.get("quantity", 1),
        },
    )


ORDER_ACTIONS = {
    "place": order_place
}


# ============================================================
# Dispatcher
# ============================================================
def dispatch_payload(name, payload):
    cmd = payload.get("command")

    # ---------- PRODUCT ----------
    if cmd in PRODUCT_ACTIONS:
        PRODUCT_ACTIONS[cmd](payload)
        return

    # ---------- USER ----------
    if cmd in USER_ACTIONS:
        USER_ACTIONS[cmd](payload)
        return

    # ---------- PRODUCT GET ----------
    if "id" in payload and "command" not in payload:
        send_request("GET", f"/product/{payload['id']}")
        return

    raise ValueError(f"Unknown command: {cmd}")
# Entry point
# ============================================================
def main(filename):
    with open(filename) as f:
        workload = json.load(f)

    # CSC301 format → dict of payloads
    if not isinstance(workload, dict):
        raise ValueError("Expected top-level JSON object")

    for name, payload in workload.items():
        try:
            print(f"Running {name}")
            dispatch_payload(name, payload)
        except Exception as e:
            print(f"ERROR {name}: {e}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: python json_workload.py <workload.json>")
        sys.exit(1)

    main(sys.argv[1])

