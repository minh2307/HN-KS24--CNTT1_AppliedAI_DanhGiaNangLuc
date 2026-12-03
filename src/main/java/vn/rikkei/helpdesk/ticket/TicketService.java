package vn.rikkei.helpdesk.ticket;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.common.BadRequestException;
import vn.rikkei.helpdesk.common.BusinessException;
import vn.rikkei.helpdesk.common.PageResponse;
import vn.rikkei.helpdesk.common.ResourceNotFoundException;

@Service
@Transactional
public class TicketService {

    /** Các bước chuyển trạng thái được phép. */
    static final Map<String, List<String>> CHUYEN = Map.of(
            "OPEN", List.of("IN_PROGRESS"),
            "IN_PROGRESS", List.of("RESOLVED"),
            "RESOLVED", List.of("CLOSED", "IN_PROGRESS"),
            "CLOSED", List.of());

    private static final Map<String, Integer> SLA_HOURS = Map.of(
            "URGENT", 4,
            "HIGH", 24,
            "MEDIUM", 72,
            "LOW", 168);

    private static final List<String> ACTIVE_STATUSES = List.of("OPEN", "IN_PROGRESS");
    private static final List<String> ALL_STATUSES = List.of("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");
    private static final List<String> ALL_PRIORITIES = List.of("LOW", "MEDIUM", "HIGH", "URGENT");

    private final TicketRepository ticketRepository;

    public TicketService(TicketRepository ticketRepository) {
        this.ticketRepository = ticketRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> search(String status, String priority, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BadRequestException("page phải >= 0, size từ 1 đến 50");
        }
        String normalizedStatus = normalizeFilter(status);
        String normalizedPriority = normalizeFilter(priority);
        PageRequest p = PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        return PageResponse.from(ticketRepository.search(normalizedStatus, normalizedPriority, p).map(TicketResponse::from));
    }

    private String normalizeFilter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public TicketResponse getById(Long id) {
        return TicketResponse.from(tim(id));
    }

    public TicketResponse create(CreateTicketRequest req) {
        Ticket t = new Ticket();
        t.setCustomerEmail(req.customerEmail().trim().toLowerCase());
        t.setSubject(req.subject().trim());
        t.setBody(req.body().trim());
        t.setPriority(req.priority() == null ? "MEDIUM" : req.priority());
        t.setStatus("OPEN");
        t.setCreatedAt(LocalDateTime.now().withNano(0));
        return TicketResponse.from(ticketRepository.save(t));
    }

    public TicketResponse changeStatus(Long id, String moi) {
        Ticket t = tim(id);
        if (!CHUYEN.getOrDefault(t.getStatus(), List.of()).contains(moi)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                    "Không chuyển được từ " + t.getStatus() + " sang " + moi);
        }
        t.setStatus(moi);
        if ("RESOLVED".equals(moi)) {
            t.setResolvedAt(LocalDateTime.now().withNano(0));
        }
        if ("IN_PROGRESS".equals(moi)) {
            t.setResolvedAt(null);
        }
        return TicketResponse.from(t);
    }

    /** Phân công nhân viên xử lý và chuyển OPEN sang IN_PROGRESS. */
    public TicketResponse assign(Long id, String assigneeEmail) {
        Ticket t = tim(id);
        if (!"OPEN".equals(t.getStatus()) && !"IN_PROGRESS".equals(t.getStatus())) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_STATE",
                    "Không thể phân công yêu cầu ở trạng thái " + t.getStatus());
        }
        if ("OPEN".equals(t.getStatus())) {
            t.setStatus("IN_PROGRESS");
        }
        t.setAssignee(assigneeEmail.trim().toLowerCase(Locale.ROOT));
        return TicketResponse.from(t);
    }

    /** Trả về danh sách ticket đang mở bị trễ cam kết thời gian xử lý (SLA). */
    @Transactional(readOnly = true)
    public List<SlaBreachResponse> getSlaBreaches() {
        LocalDateTime now = LocalDateTime.now();
        return ticketRepository.findByStatusIn(ACTIVE_STATUSES).stream()
                .map(t -> toSlaBreachIfExceeded(t, now))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingLong((SlaBreachResponse r) -> r.hoursOpen() - r.slaHours())
                        .reversed()
                        .thenComparingLong(SlaBreachResponse::id))
                .toList();
    }

    private SlaBreachResponse toSlaBreachIfExceeded(Ticket t, LocalDateTime now) {
        Integer slaHours = SLA_HOURS.get(t.getPriority());
        if (slaHours == null || t.getCreatedAt() == null) {
            return null;
        }
        long hoursOpen = Duration.between(t.getCreatedAt(), now).toHours();
        if (hoursOpen <= slaHours) {
            return null;
        }
        return new SlaBreachResponse(
                t.getId(),
                t.getSubject(),
                t.getPriority(),
                t.getStatus(),
                t.getCreatedAt(),
                hoursOpen,
                slaHours);
    }

    /** Thống kê tổng số ticket theo trạng thái và mức ưu tiên. */
    @Transactional(readOnly = true)
    public TicketStatsResponse getStats() {
        Map<String, Long> byStatus = initCounts(ALL_STATUSES);
        Map<String, Long> byPriority = initCounts(ALL_PRIORITIES);
        List<Ticket> tickets = ticketRepository.findAll();
        for (Ticket t : tickets) {
            if (t.getStatus() != null && byStatus.containsKey(t.getStatus())) {
                byStatus.merge(t.getStatus(), 1L, Long::sum);
            }
            if (t.getPriority() != null && byPriority.containsKey(t.getPriority())) {
                byPriority.merge(t.getPriority(), 1L, Long::sum);
            }
        }
        return new TicketStatsResponse(tickets.size(), byStatus, byPriority);
    }

    private Map<String, Long> initCounts(List<String> keys) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String key : keys) {
            counts.put(key, 0L);
        }
        return counts;
    }

    Ticket tim(Long id) {
        return ticketRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy yêu cầu hỗ trợ id=" + id));
    }
}
