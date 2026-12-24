#!/usr/bin/env python3
"""
Tomato Live load simulator (G2):
Seeds 100 moving riders, 10 restaurants, and 50 customers via POST /api/eval/actors,
creates 200 idempotent orders, signs payment webhooks, advances orders to READY,
streams rider location pings every 5 seconds, and accepts dispatch offers concurrently.

Usage:
  python scripts/simulate.py --base-url http://localhost:8080 --orders 200 --riders 100
"""

import argparse
import hashlib
import hmac
import json
import random
import threading
import time
import urllib.error
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor

WEBHOOK_SECRET = "whsec_aiopen_r2_test"


def http_json(method, url, body=None, headers=None, timeout=15):
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, (json.loads(raw) if raw else None)
    except urllib.error.HTTPError as err:
        raw = err.read().decode("utf-8")
        try:
            payload = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            payload = raw
        return err.code, payload


def sign_webhook(raw_body: str, secret: str) -> str:
    ts = str(int(time.time()))
    mac = hmac.new(secret.encode("utf-8"), f"{ts}.{raw_body}".encode("utf-8"), hashlib.sha256).hexdigest()
    return f"t={ts},v1={mac}"


def main():
    parser = argparse.ArgumentParser(description="Tomato Live order dispatch simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--restaurants", type=int, default=10)
    parser.add_argument("--customers", type=int, default=50)
    parser.add_argument("--capacity", type=int, default=2)
    parser.add_argument("--secret", default=WEBHOOK_SECRET)
    parser.add_argument("--duration", type=int, default=90, help="Seconds to run rider simulation")
    args = parser.parse_args()

    base = args.base_url.rstrip("/")
    center = {"lat": 12.9716, "lng": 77.5946}

    print(f"Seeding {args.riders} riders, {args.restaurants} restaurants, {args.customers} customers...")
    status, actors = http_json(
        "POST",
        f"{base}/api/eval/actors",
        {
            "riders": args.riders,
            "restaurants": args.restaurants,
            "customers": args.customers,
            "near": center,
            "rider_capacity": args.capacity,
        },
    )
    if status != 200:
        raise SystemExit(f"Failed to seed actors ({status}): {actors}")

    riders = actors["riders"]
    restaurants = actors["restaurants"]
    customers = actors["customers"]

    # Fetch first menu item for each restaurant
    menu_by_rest = {}
    for rest in restaurants:
        st, items = http_json(
            "GET",
            f"{base}/api/restaurants/{rest['id']}/menu",
            headers={"Authorization": f"Bearer {rest['token']}"},
        )
        if st == 200 and items:
            menu_by_rest[rest["id"]] = items[0]["id"]

    stop_event = threading.Event()
    stats = {"accepted_offers": 0, "offer_conflicts": 0, "pings": 0, "orders_ready": 0, "errors": 0}
    lock = threading.Lock()

    def rider_loop(rider):
        lat = center["lat"] + random.uniform(-0.02, 0.02)
        lng = center["lng"] + random.uniform(-0.02, 0.02)
        headers = {"Authorization": f"Bearer {rider['token']}"}
        while not stop_event.is_set():
            lat += random.uniform(-0.0008, 0.0008)
            lng += random.uniform(-0.0008, 0.0008)
            st, _ = http_json("POST", f"{base}/api/riders/{rider['id']}/location", {"latitude": lat, "longitude": lng}, headers)
            if st == 200:
                with lock:
                    stats["pings"] += 1

            st, offers_resp = http_json("GET", f"{base}/api/riders/{rider['id']}/offers", headers=headers)
            if st == 200 and offers_resp:
                for offer in offers_resp.get("offers", []):
                    ast, _ = http_json(
                        "POST",
                        f"{base}/api/riders/{rider['id']}/offers/{offer['offer_id']}/accept",
                        headers=headers,
                    )
                    with lock:
                        if ast == 200:
                            stats["accepted_offers"] += 1
                        else:
                            stats["offer_conflicts"] += 1

            stop_event.wait(5.0)

    def place_and_ready_order(idx):
        cust = customers[idx % len(customers)]
        rest = restaurants[idx % len(restaurants)]
        item_id = menu_by_rest.get(rest["id"])
        if not item_id:
            with lock:
                stats["errors"] += 1
            return

        idem_key = f"sim-{uuid.uuid4()}"
        st, order = http_json(
            "POST",
            f"{base}/api/orders",
            {
                "restaurantId": rest["id"],
                "items": [{"menuItemId": item_id, "quantity": 1}],
                "deliveryAddress": f"Sim Address #{idx}",
                "deliveryLatitude": center["lat"] + random.uniform(-0.025, 0.025),
                "deliveryLongitude": center["lng"] + random.uniform(-0.025, 0.025),
            },
            headers={"Authorization": f"Bearer {cust['token']}", "Idempotency-Key": idem_key},
        )
        if st not in (200, 201) or not order:
            with lock:
                stats["errors"] += 1
            return

        order_id = order["id"]
        total = order["total"]

        # Send signed payment.succeeded webhook
        webhook_payload = json.dumps(
            {"id": f"evt_{uuid.uuid4().hex}", "type": "payment.succeeded", "data": {"order_id": order_id, "amount": total}},
            separators=(",", ":"),
        )
        sig = sign_webhook(webhook_payload, args.secret)
        req = urllib.request.Request(
            f"{base}/api/payments/webhook",
            data=webhook_payload.encode("utf-8"),
            headers={"Content-Type": "application/json", "X-Signature": sig},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=15) as resp:
                if resp.status != 200:
                    raise RuntimeError("webhook failed")
        except Exception:
            with lock:
                stats["errors"] += 1
            return

        rest_headers = {"Authorization": f"Bearer {rest['token']}"}
        st1, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "ACCEPTED"}, rest_headers)
        st2, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "READY"}, rest_headers)
        with lock:
            if st1 == 200 and st2 == 200:
                stats["orders_ready"] += 1
            else:
                stats["errors"] += 1

    rider_threads = [threading.Thread(target=rider_loop, args=(r,), daemon=True) for r in riders]
    for t in rider_threads:
        t.start()

    start = time.time()
    print(f"Dispatching {args.orders} orders concurrently...")
    with ThreadPoolExecutor(max_workers=20) as pool:
        list(pool.map(place_and_ready_order, range(args.orders)))

    remaining = max(0, args.duration - (time.time() - start))
    if remaining > 0:
        print(f"Orders submitted. Letting riders ping and accept offers for {int(remaining)}s...")
        time.sleep(remaining)

    stop_event.set()
    print("Simulation complete:")
    print(json.dumps(stats, indent=2))


if __name__ == "__main__":
    main()
