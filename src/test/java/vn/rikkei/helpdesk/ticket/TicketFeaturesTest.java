package vn.rikkei.helpdesk.ticket;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TicketFeaturesTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void assign_transitionsOpenToInProgressAndReassignsWithLowercaseEmail() throws Exception {
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "CS5@HelpDesk.VN"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"));

        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "CS9@HelpDesk.VN"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs9@helpdesk.vn"));
    }

    @Test
    void assign_handlesValidation400NotFound404AndInvalidState409() throws Exception {
        mvc.perform(post("/api/tickets/1/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "khong-phai-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("assignee"));

        mvc.perform(post("/api/tickets/9999/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs5@helpdesk.vn"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/tickets/3/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assignee": "cs5@helpdesk.vn"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
    }

    @Test
    void slaBreaches_returnsBreachedActiveTicketsSortedByDelayDescThenIdAsc() throws Exception {
        // Sample data: id=1 (HIGH, SLA 24, ~30h -> delay 6), id=2 (URGENT, SLA 4, ~6h -> delay 2)
        // Add an exact boundary ticket (hoursOpen == 4 -> not breached) and a tie on delay=6 (higher id)
        Ticket exactBoundary = new Ticket();
        exactBoundary.setCustomerEmail("boundary@example.com");
        exactBoundary.setSubject("Exact boundary");
        exactBoundary.setBody("Not breached yet");
        exactBoundary.setPriority("URGENT");
        exactBoundary.setStatus("OPEN");
        exactBoundary.setCreatedAt(LocalDateTime.now().minusHours(4).plusMinutes(5));
        ticketRepository.save(exactBoundary);

        Ticket tiedDelay = new Ticket();
        tiedDelay.setCustomerEmail("tie@example.com");
        tiedDelay.setSubject("Tied SLA delay 6h");
        tiedDelay.setBody("Urgent 10h");
        tiedDelay.setPriority("URGENT");
        tiedDelay.setStatus("OPEN");
        tiedDelay.setCreatedAt(LocalDateTime.now().minusHours(10).minusMinutes(1));
        tiedDelay = ticketRepository.save(tiedDelay);

        mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].slaHours").value(24))
                .andExpect(jsonPath("$[0].hoursOpen").value(30))
                .andExpect(jsonPath("$[0].subject").value("Không đăng nhập được"))
                .andExpect(jsonPath("$[1].id").value(tiedDelay.getId()))
                .andExpect(jsonPath("$[1].slaHours").value(4))
                .andExpect(jsonPath("$[1].hoursOpen").value(10))
                .andExpect(jsonPath("$[2].id").value(2))
                .andExpect(jsonPath("$[2].slaHours").value(4))
                .andExpect(jsonPath("$[2].hoursOpen").value(6));
    }

    @Test
    void stats_returnsTotalAndAllFourKeysPerGroupEvenWhenZero() throws Exception {
        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.byStatus.OPEN").value(2))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(1))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(1))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(0))
                .andExpect(jsonPath("$.byPriority.LOW").value(1))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(1))
                .andExpect(jsonPath("$.byPriority.HIGH").value(1))
                .andExpect(jsonPath("$.byPriority.URGENT").value(1));
    }
}
