#!/usr/bin/env python3
"""
OrderPulse load simulator:
Seeds moving riders, restaurants, and customers via POST /api/eval/actors,
submits up to 300 orders paced over 2 minutes (configurable), signs payment webhooks,
advances orders through READY -> PICKED_UP -> DELIVERED, streams rider location pings
every 5 seconds, counts HTTP 429s and 5xxs, and FAILS (non-zero exit) if any order is
assigned to two riders or any rider exceeds carrying capacity.

Usage:
  python scripts/simulate.py --base-url http://localhost:8080 --orders 300 --riders 100 --order-window 120
"""

import argparse
import hashlib
import hmac
import json
import random
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from collections import defaultdict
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
    parser = argparse.ArgumentParser(description="OrderPulse dispatch & tracking load simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--orders", type=int, default=300)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--restaurants", type=int, default=10)
    parser.add_argument("--customers", type=int, default=50)
    parser.add_argument("--capacity", type=int, default=2)
    parser.add_argument("--secret", default=WEBHOOK_SECRET)
    parser.add_argument("--order-window", type=int, default=120, help="Seconds over which orders are paced")
    parser.add_argument("--tail-seconds", type=int, default=60, help="Extra seconds after last order for deliveries")
    args = parser.parse_args()

    base = args.base_url.rstrip("/")
    center = {"lat": 12.9716, "lng": 77.5946}

    def seed_actors_chunked(total_riders, total_restaurants, total_customers, chunk_size=20):
        all_riders, all_restaurants, all_customers = [], [], []
        rem_r, rem_rest, rem_c = total_riders, total_restaurants, total_customers
        batch_idx = 0
        while rem_r > 0 or rem_rest > 0 or rem_c > 0:
            batch_idx += 1
            take_r = min(chunk_size, rem_r)
            take_rest = min(5, rem_rest)
            take_c = min(chunk_size, rem_c)
            st, part = http_json(
                "POST",
                f"{base}/api/eval/actors",
                {
                    "riders": take_r,
                    "restaurants": take_rest,
                    "customers": take_c,
                    "near": center,
                    "rider_capacity": args.capacity,
                },
                timeout=90,
            )
            if st != 200 or not part:
                raise SystemExit(f"Failed to seed actor batch {batch_idx} ({st}): {part}")
            all_riders.extend(part.get("riders", []))
            all_restaurants.extend(part.get("restaurants", []))
            all_customers.extend(part.get("customers", []))
            rem_r -= take_r
            rem_rest -= take_rest
            rem_c -= take_c
            print(
                f"  seeded batch {batch_idx}: "
                f"{len(all_riders)}/{total_riders} riders, "
                f"{len(all_restaurants)}/{total_restaurants} restaurants, "
                f"{len(all_customers)}/{total_customers} customers"
            )
        return all_riders, all_restaurants, all_customers

    print(f"Seeding {args.riders} riders, {args.restaurants} restaurants, {args.customers} customers...")
    riders, restaurants, customers = seed_actors_chunked(args.riders, args.restaurants, args.customers)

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
    lock = threading.Lock()
    stats = {
        "accepted_offers": 0,
        "offer_conflicts": 0,
        "picked_up": 0,
        "delivered": 0,
        "pings": 0,
        "orders_ready": 0,
        "http_429": 0,
        "http_5xx": 0,
        "errors": 0,
        "double_assignments": 0,
        "capacity_violations": 0,
    }
    accepted_riders_by_order = defaultdict(set)
    active_orders_by_rider = defaultdict(set)

    def record_status(code):
        if code == 429:
            with lock:
                stats["http_429"] += 1
        elif 500 <= code <= 599:
            with lock:
                stats["http_5xx"] += 1

    def rider_loop(rider):
        rider_id = rider["id"]
        capacity = rider.get("capacity", args.capacity)
        lat = center["lat"] + random.uniform(-0.02, 0.02)
        lng = center["lng"] + random.uniform(-0.02, 0.02)
        headers = {"Authorization": f"Bearer {rider['token']}"}
        while not stop_event.is_set():
            lat += random.uniform(-0.0008, 0.0008)
            lng += random.uniform(-0.0008, 0.0008)
            st, _ = http_json("POST", f"{base}/api/riders/{rider_id}/location", {"latitude": lat, "longitude": lng}, headers)
            record_status(st)
            if st == 200:
                with lock:
                    stats["pings"] += 1

            st, offers_resp = http_json("GET", f"{base}/api/riders/{rider_id}/offers", headers=headers)
            record_status(st)
            if st == 200 and offers_resp:
                for offer in offers_resp.get("offers", []):
                    oid = offer["order_id"]
                    ast, _ = http_json(
                        "POST",
                        f"{base}/api/riders/{rider_id}/offers/{offer['offer_id']}/accept",
                        headers=headers,
                    )
                    record_status(ast)
                    if ast == 200:
                        with lock:
                            stats["accepted_offers"] += 1
                            accepted_riders_by_order[oid].add(rider_id)
                            if len(accepted_riders_by_order[oid]) > 1:
                                stats["double_assignments"] += 1
                            active_orders_by_rider[rider_id].add(oid)
                            if len(active_orders_by_rider[rider_id]) > capacity:
                                stats["capacity_violations"] += 1

                        pst, _ = http_json("POST", f"{base}/api/orders/{oid}/status", {"status": "PICKED_UP"}, headers)
                        record_status(pst)
                        if pst == 200:
                            with lock:
                                stats["picked_up"] += 1
                            dst, _ = http_json("POST", f"{base}/api/orders/{oid}/status", {"status": "DELIVERED"}, headers)
                            record_status(dst)
                            if dst == 200:
                                with lock:
                                    stats["delivered"] += 1
                                    active_orders_by_rider[rider_id].discard(oid)
                    else:
                        with lock:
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
        record_status(st)
        if st not in (200, 201) or not order:
            with lock:
                stats["errors"] += 1
            return

        order_id = order["id"]
        total = order["total"]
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
                record_status(resp.status)
                if resp.status != 200:
                    raise RuntimeError("webhook failed")
        except urllib.error.HTTPError as err:
            record_status(err.code)
            with lock:
                stats["errors"] += 1
            return
        except Exception:
            with lock:
                stats["errors"] += 1
            return

        rest_headers = {"Authorization": f"Bearer {rest['token']}"}
        st1, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "ACCEPTED"}, rest_headers)
        record_status(st1)
        st2, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "READY"}, rest_headers)
        record_status(st2)
        with lock:
            if st1 == 200 and st2 == 200:
                stats["orders_ready"] += 1
            else:
                stats["errors"] += 1

    rider_threads = [threading.Thread(target=rider_loop, args=(r,), daemon=True) for r in riders]
    for t in rider_threads:
        t.start()

    interval = args.order_window / max(1, args.orders)
    print(f"Dispatching {args.orders} orders over {args.order_window}s ({interval:.2f}s pacing)...")
    with ThreadPoolExecutor(max_workers=20) as pool:
        futures = []
        for idx in range(args.orders):
            futures.append(pool.submit(place_and_ready_order, idx))
            if interval > 0 and idx < args.orders - 1:
                time.sleep(interval)
        for f in futures:
            f.result()

    if args.tail_seconds > 0:
        print(f"All orders submitted. Letting riders finish deliveries for {args.tail_seconds}s...")
        time.sleep(args.tail_seconds)

    stop_event.set()
    print("Simulation complete:")
    print(json.dumps(stats, indent=2))

    if stats["double_assignments"] > 0 or stats["capacity_violations"] > 0:
        print(
            f"FAIL: double_assignments={stats['double_assignments']}, "
            f"capacity_violations={stats['capacity_violations']}",
            file=sys.stderr,
        )
        sys.exit(1)
    print("PASS: Zero double assignments and zero capacity violations.")


if __name__ == "__main__":
    main()
