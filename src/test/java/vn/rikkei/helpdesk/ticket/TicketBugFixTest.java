package vn.rikkei.helpdesk.ticket;

import static org.hamcrest.Matchers.greaterThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
class TicketBugFixTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void b1_searchReturnsNewestFirstAndHandlesBlankFilters() throws Exception {
        LocalDateTime sameTime = LocalDateTime.now().plusHours(1).withNano(0);
        Ticket olderId = new Ticket();
        olderId.setCustomerEmail("a@example.com");
        olderId.setSubject("First same-time ticket");
        olderId.setBody("Body 1");
        olderId.setPriority("LOW");
        olderId.setStatus("OPEN");
        olderId.setCreatedAt(sameTime);
        olderId = ticketRepository.save(olderId);

        Ticket newerId = new Ticket();
        newerId.setCustomerEmail("b@example.com");
        newerId.setSubject("Second same-time ticket");
        newerId.setBody("Body 2");
        newerId.setPriority("LOW");
        newerId.setStatus("OPEN");
        newerId.setCreatedAt(sameTime);
        newerId = ticketRepository.save(newerId);

        mvc.perform(get("/api/tickets")
                        .param("status", "")
                        .param("priority", "")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.content[0].id").value(newerId.getId()))
                .andExpect(jsonPath("$.content[1].id").value(olderId.getId()));
    }

    @Test
    void b2_rejectOpenToClosedDirectlyWith409() throws Exception {
        mvc.perform(patch("/api/tickets/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CLOSED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"));
    }

    @Test
    void b3_resolvedSetsResolvedAtAndReopenClearsIt() throws Exception {
        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "RESOLVED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());

        mvc.perform(patch("/api/tickets/2/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "IN_PROGRESS"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.resolvedAt").isEmpty());

        mvc.perform(patch("/api/tickets/3/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CLOSED"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());

        mvc.perform(get("/api/articles").param("category", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(greaterThan(0)));
    }
}
