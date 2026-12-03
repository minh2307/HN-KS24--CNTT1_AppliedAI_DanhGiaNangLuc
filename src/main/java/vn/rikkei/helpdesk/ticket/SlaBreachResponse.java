package vn.rikkei.helpdesk.ticket;

import java.time.LocalDateTime;

/** Phần tử trả về của API thống kê các ticket quá hạn SLA. */
public record SlaBreachResponse(
        Long id,
        String subject,
        String priority,
        String status,
        LocalDateTime createdAt,
        long hoursOpen,
        int slaHours) {
}
