package com.tomato.admin;

import com.tomato.auth.AuthPrincipal;
import com.tomato.auth.Role;
import com.tomato.auth.UserEntity;
import com.tomato.common.ApiException;
import jakarta.persistence.EntityManager;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Real PostgreSQL-backed admin metrics and user directory using Hibernate.
 * Strictly restricted to ADMIN role. Never returns password hashes.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final EntityManager em;

    public AdminController(EntityManager em) {
        this.em = em;
    }

    public record HourlyBucket(String label, long orders) {
    }

    public record AdminDashboardResponse(
            long customersCount,
            long restaurantsCount,
            long ridersCount,
            long totalOrders,
            long activeOrders,
            long deliveredOrders,
            long paidOrders,
            long totalPaidPaise,
            long pendingOffers,
            long remainingJobs,
            long doubleAssignments,
            long overCapacityRiders,
            List<HourlyBucket> hourlyOrders
    ) {
    }

    public record AdminUserSummary(UUID id, String email, String role, Instant createdAt) {
    }

    @GetMapping("/dashboard")
    @SuppressWarnings("unchecked")
    public AdminDashboardResponse dashboard(@AuthenticationPrincipal AuthPrincipal actor) {
        requireAdmin(actor);

        long customers = count("SELECT COUNT(*) FROM users WHERE role = 'CUSTOMER'");
        long restaurants = count("SELECT COUNT(*) FROM restaurants");
        long riders = count("SELECT COUNT(*) FROM riders");
        long totalOrders = count("SELECT COUNT(*) FROM orders");
        long activeOrders = count("SELECT COUNT(*) FROM orders WHERE status NOT IN ('DELIVERED', 'CANCELLED')");
        long deliveredOrders = count("SELECT COUNT(*) FROM orders WHERE status = 'DELIVERED'");
        long paidOrders = count("SELECT COUNT(*) FROM orders WHERE payment_status = 'PAID'");
        long totalPaidPaise = count("SELECT COALESCE(SUM(total), 0) FROM orders WHERE payment_status = 'PAID'");
        long pendingOffers = count("SELECT COUNT(*) FROM offers WHERE status = 'PENDING'");
        long remainingJobs = count("SELECT COUNT(*) FROM dispatch_jobs");
        long doubleAssignments = count("""
                SELECT COUNT(*) FROM (
                    SELECT order_id FROM offers WHERE status = 'ACCEPTED'
                    GROUP BY order_id HAVING COUNT(*) > 1
                ) t
                """);
        long overCapacity = count("SELECT COUNT(*) FROM riders WHERE load < 0 OR load > capacity");

        List<Object[]> rows = em.createNativeQuery("""
                        SELECT to_char(date_trunc('hour', created_at), 'HH24:00') AS bucket,
                               COUNT(*) AS cnt
                        FROM orders
                        GROUP BY date_trunc('hour', created_at)
                        ORDER BY date_trunc('hour', created_at) ASC
                        LIMIT 24
                        """)
                .getResultList();

        List<HourlyBucket> hourly = rows.stream()
                .map(row -> new HourlyBucket((String) row[0], ((Number) row[1]).longValue()))
                .toList();

        return new AdminDashboardResponse(
                customers, restaurants, riders, totalOrders, activeOrders, deliveredOrders,
                paidOrders, totalPaidPaise, pendingOffers, remainingJobs,
                doubleAssignments, overCapacity, hourly
        );
    }

    @GetMapping("/users")
    public List<AdminUserSummary> listUsers(@AuthenticationPrincipal AuthPrincipal actor) {
        requireAdmin(actor);
        return em.createQuery(
                        "SELECT u FROM UserEntity u ORDER BY u.createdAt DESC", UserEntity.class)
                .setMaxResults(200)
                .getResultList()
                .stream()
                .map(u -> new AdminUserSummary(u.getId(), u.getEmail(), u.getRole().name(), u.getCreatedAt()))
                .toList();
    }

    private long count(String sql) {
        Object value = em.createNativeQuery(sql).getSingleResult();
        return value == null ? 0L : ((Number) value).longValue();
    }

    private static void requireAdmin(AuthPrincipal actor) {
        if (actor == null || actor.role() != Role.ADMIN) {
            throw ApiException.forbidden("ADMIN_REQUIRED", "Only administrators can access this resource");
        }
    }
}
