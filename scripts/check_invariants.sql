-- Tomato Live invariant verification queries.
-- Every query below MUST return 0 rows after a load run.

-- 1. No order has more than one PENDING offer
SELECT order_id, COUNT(*) AS pending_offers
FROM offers
WHERE status = 'PENDING'
GROUP BY order_id
HAVING COUNT(*) > 1;

-- 2. No order has more than one ACCEPTED offer (double assignment check)
SELECT order_id, COUNT(*) AS accepted_offers
FROM offers
WHERE status = 'ACCEPTED'
GROUP BY order_id
HAVING COUNT(*) > 1;

-- 3. No rider is over capacity or negative load
SELECT user_id, load, capacity
FROM riders
WHERE load < 0 OR load > capacity;

-- 4. No READY/ASSIGNED order is missing its rider when an offer was accepted
SELECT o.id AS order_id, o.status, o.rider_id, f.rider_id AS accepted_rider_id
FROM orders o
JOIN offers f ON f.order_id = o.id AND f.status = 'ACCEPTED'
WHERE o.rider_id IS NULL OR o.rider_id <> f.rider_id;

-- 5. No orphan dispatch jobs remain for delivered/cancelled/assigned orders
SELECT j.order_id, o.status, o.rider_id
FROM dispatch_jobs j
JOIN orders o ON o.id = j.order_id
WHERE o.status IN ('DELIVERED', 'CANCELLED') OR o.rider_id IS NOT NULL;
