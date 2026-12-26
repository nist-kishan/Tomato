#!/usr/bin/env python3
"""
Tomato Live end-to-end simulator (standard library only).

Default (Day 4 / G2):
    python scripts/simulate.py --orders 200 --riders 100

Day 5 load test (300 orders):
    python scripts/simulate.py --orders 300 --riders 100 --workers 16

Requires EVAL_HOOKS_ENABLED=true and PAYMENT_WEBHOOK_SECRET matching the server.
"""

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import os
import random
import time
import urllib.error
import urllib.request
import uuid


def http_json(method, url, body=None, headers=None, timeout=15):
    data = None if body is None else json.dumps(body).encode("utf-8")
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read()
            return resp.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as exc:
        raw = exc.read()
        try:
            payload = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            payload = {"raw": raw.decode("utf-8", errors="replace")}
        return exc.code, payload


def sign_webhook(secret, timestamp, raw_bytes):
    mac = hmac.new(secret.encode("utf-8"), digestmod=hashlib.sha256)
    mac.update(f"{timestamp}.".encode("utf-8"))
    mac.update(raw_bytes)
    return mac.hexdigest()


def create_actor(base_url, role, email_prefix, extra=None):
    payload = {"email": f"{email_prefix}-{uuid.uuid4().hex[:8]}@sim.tomato.dev", "role": role}
    if extra:
        payload.update(extra)
    status, data = http_json("POST", f"{base_url}/api/eval/actors", payload)
    if status != 201:
        raise RuntimeError(f"Failed to create {role}: {status} {data}")
    return data


def ping_rider(base_url, rider, center_lat, center_lng):
    lat = center_lat + random.uniform(-0.02, 0.02)
    lng = center_lng + random.uniform(-0.02, 0.02)
    status, _ = http_json(
        "POST",
        f"{base_url}/api/locations/ping",
        {"lat": lat, "lng": lng},
        headers={"Authorization": f"Bearer {rider['token']}"},
    )
    return status == 204


def run_order_lifecycle(base_url, secret, customer, restaurant, riders_by_id, center_lat, center_lng):
    idem_key = f"sim-{uuid.uuid4()}"
    total = random.choice([15000, 25000, 35000, 45000])
    drop_lat = center_lat + random.uniform(-0.025, 0.025)
    drop_lng = center_lng + random.uniform(-0.025, 0.025)

    # 1. Create order
    status, order = http_json(
        "POST",
        f"{base_url}/api/orders",
        {"restaurantId": restaurant["userId"], "total": total, "dropLat": drop_lat, "dropLng": drop_lng},
        headers={"Authorization": f"Bearer {customer['token']}", "Idempotency-Key": idem_key},
    )
    if status not in (200, 201):
        return ("create_failed", status, order)
    order_id = order["id"]

    # 2. Send signed payment webhook
    ts = str(int(time.time()))
    webhook_body = json.dumps({"event_id": f"evt-{uuid.uuid4()}", "order_id": order_id, "amount": total}).encode("utf-8")
    sig = sign_webhook(secret, ts, webhook_body)
    req = urllib.request.Request(
        f"{base_url}/api/payments/webhook",
        data=webhook_body,
        headers={"Content-Type": "application/json", "X-Tomato-Timestamp": ts, "X-Tomato-Signature": sig},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=15) as resp:
        if resp.status != 200:
            return ("payment_failed", resp.status, None)

    # 3. Restaurant accepts & marks READY
    for next_status in ("ACCEPTED", "READY"):
        st, body = http_json(
            "POST",
            f"{base_url}/api/orders/{order_id}/transition",
            {"status": next_status},
            headers={"Authorization": f"Bearer {restaurant['token']}"},
        )
        if st != 200:
            return (f"transition_{next_status}_failed", st, body)

    # 4. Poll riders' pending offers and accept/deliver (short timeout window)
    deadline = time.time() + 15.0
    while time.time() < deadline:
        for rider_id, rider in list(riders_by_id.items()):
            st, offers = http_json(
                "GET",
                f"{base_url}/api/offers",
                headers={"Authorization": f"Bearer {rider['token']}"},
            )
            if st == 200 and offers:
                for offer in offers:
                    if offer["orderId"] == order_id:
                        acc_st, _ = http_json(
                            "POST",
                            f"{base_url}/api/offers/{offer['id']}/accept",
                            headers={"Authorization": f"Bearer {rider['token']}"},
                        )
                        if acc_st == 200:
                            http_json(
                                "POST",
                                f"{base_url}/api/orders/{order_id}/transition",
                                {"status": "PICKED_UP"},
                                headers={"Authorization": f"Bearer {rider['token']}"},
                            )
                            http_json(
                                "POST",
                                f"{base_url}/api/orders/{order_id}/transition",
                                {"status": "DELIVERED"},
                                headers={"Authorization": f"Bearer {rider['token']}"},
                            )
                            return ("delivered", order_id, rider_id)
        time.sleep(0.3)

    return ("ready_unassigned_timeout", order_id, None)


def main():
    parser = argparse.ArgumentParser(description="Tomato Live load simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--workers", type=int, default=12)
    parser.add_argument("--webhook-secret", default=os.environ.get("PAYMENT_WEBHOOK_SECRET", "change-me-webhook-secret"))
    args = parser.parse_args()

    center_lat, center_lng = 12.9716, 77.5946
    start = time.time()

    print(f"Seeding 1 restaurant, 1 customer, {args.riders} riders...")
    restaurant = create_actor(args.base_url, "RESTAURANT", "rest", {"restaurantName": "Sim Kitchen", "lat": center_lat, "lng": center_lng})
    customer = create_actor(args.base_url, "CUSTOMER", "cust")
    riders = [create_actor(args.base_url, "RIDER", f"rider{i}", {"capacity": 2}) for i in range(args.riders)]
    riders_by_id = {r["userId"]: r for r in riders}

    print("Pinging rider locations...")
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        list(pool.map(lambda r: ping_rider(args.base_url, r, center_lat, center_lng), riders))

    print(f"Submitting {args.orders} orders across {args.workers} workers...")
    counts = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = [
            pool.submit(run_order_lifecycle, args.base_url, args.webhook_secret, customer, restaurant, riders_by_id, center_lat, center_lng)
            for _ in range(args.orders)
        ]
        for f in concurrent.futures.as_completed(futures):
            outcome = f.result()[0]
            counts[outcome] = counts.get(outcome, 0) + 1

    elapsed = time.time() - start
    print(f"\nCompleted in {elapsed:.1f}s")
    for k, v in sorted(counts.items()):
        print(f"  {k}: {v}")


if __name__ == "__main__":
    main()
