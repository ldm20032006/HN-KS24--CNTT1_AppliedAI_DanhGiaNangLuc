package vn.rikkei.helpdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.helpdesk.ticket.Ticket;
import vn.rikkei.helpdesk.ticket.TicketRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TicketFeatureTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private Ticket saveTicket(String subject, String priority, String status, String assignee, LocalDateTime createdAt) {
        Ticket t = new Ticket();
        t.setCustomerEmail("khach@example.com");
        t.setSubject(subject);
        t.setBody("Mô tả cho " + subject);
        t.setPriority(priority);
        t.setStatus(status);
        t.setAssignee(assignee);
        t.setCreatedAt(createdAt);
        return ticketRepository.saveAndFlush(t);
    }

    @Test
    void assign_openChuyenSangInProgressVaLuuEmailChuThuong() throws Exception {
        Ticket t = saveTicket("Assign OPEN", "HIGH", "OPEN", null, LocalDateTime.now().withNano(0));

        mvc.perform(post("/api/tickets/" + t.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"CS5@HelpDesk.VN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(t.getId()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs5@helpdesk.vn"))
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()));
    }

    @Test
    void assign_inProgressDoiNguoiGiuNguyenStatus() throws Exception {
        Ticket t = saveTicket("Assign IN_PROGRESS", "MEDIUM", "IN_PROGRESS", "cs1@helpdesk.vn",
                LocalDateTime.now().withNano(0));

        mvc.perform(post("/api/tickets/" + t.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"CS9@HELPDESK.VN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.assignee").value("cs9@helpdesk.vn"))
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()));
    }

    @Test
    void assign_emailSaiHoacRongTra400ValidationFailed() throws Exception {
        Ticket t = saveTicket("Assign invalid email", "LOW", "OPEN", null, LocalDateTime.now().withNano(0));

        mvc.perform(post("/api/tickets/" + t.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"khong-hop-le\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[0].field").value("assignee"));

        mvc.perform(post("/api/tickets/" + t.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
    }

    @Test
    void assign_khongTonTaiTra404NotFound() throws Exception {
        mvc.perform(post("/api/tickets/999999/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void assign_resolvedVaClosedTra409InvalidState() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Ticket resolved = saveTicket("Assign RESOLVED", "HIGH", "RESOLVED", "cs2@helpdesk.vn", now.minusHours(10));
        Ticket closed = saveTicket("Assign CLOSED", "HIGH", "CLOSED", "cs2@helpdesk.vn", now.minusHours(20));

        mvc.perform(post("/api/tickets/" + resolved.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        mvc.perform(post("/api/tickets/" + closed.getId() + "/assign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\":\"cs5@helpdesk.vn\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
    }

    @Test
    void slaBreaches_locDungSlaSapXepVaBoQuaPriorityLa() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        // Dùng mốc phút an toàn (-30 phút) để tránh dao động biên giờ khi chạy test
        Ticket urgentTre = saveTicket("SLA-urgent-tre", "URGENT", "OPEN", null, now.minusHours(5).minusMinutes(30));
        Ticket highTreLon = saveTicket("SLA-high-tre-lon", "HIGH", "IN_PROGRESS", "cs1@helpdesk.vn", now.minusHours(30).minusMinutes(30));
        Ticket tie1 = saveTicket("SLA-tie-1", "URGENT", "OPEN", null, now.minusHours(14).minusMinutes(30));
        Ticket tie2 = saveTicket("SLA-tie-2", "URGENT", "OPEN", null, now.minusHours(14).minusMinutes(30));
        assertThat(tie1.getId()).isLessThan(tie2.getId());

        Ticket highChuaTre = saveTicket("SLA-high-ok", "HIGH", "OPEN", null, now.minusHours(10).minusMinutes(30));
        Ticket dungBien = saveTicket("SLA-dung-bien", "URGENT", "OPEN", null, now.minusHours(4).minusMinutes(10));
        Ticket daResolved = saveTicket("SLA-resolved-loai", "MEDIUM", "RESOLVED", "cs2@helpdesk.vn", now.minusHours(100).minusMinutes(30));
        Ticket priorityLa = saveTicket("SLA-priority-la", "WEIRD", "OPEN", null, now.minusHours(500));

        String body = mvc.perform(get("/api/tickets/sla-breaches"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode arr = objectMapper.readTree(body);
        assertThat(arr.isArray()).isTrue();

        Map<Long, JsonNode> byId = new HashMap<>();
        List<Long> orderedIds = new ArrayList<>();
        List<Long> excesses = new ArrayList<>();
        for (JsonNode item : arr) {
            long id = item.get("id").asLong();
            long hoursOpen = item.get("hoursOpen").asLong();
            long slaHours = item.get("slaHours").asLong();
            assertThat(hoursOpen).isGreaterThan(slaHours);
            byId.put(id, item);
            orderedIds.add(id);
            excesses.add(hoursOpen - slaHours);
        }

        // Các ticket trễ SLA có mặt với đúng hoursOpen/slaHours/createdAt
        assertThat(byId).containsKeys(urgentTre.getId(), highTreLon.getId(), tie1.getId(), tie2.getId());
        assertThat(byId.get(urgentTre.getId()).get("hoursOpen").asLong()).isEqualTo(5L);
        assertThat(byId.get(urgentTre.getId()).get("slaHours").asLong()).isEqualTo(4L);
        assertThat(LocalDateTime.parse(byId.get(urgentTre.getId()).get("createdAt").asText()))
                .isEqualTo(urgentTre.getCreatedAt());

        assertThat(byId.get(highTreLon.getId()).get("hoursOpen").asLong()).isEqualTo(30L);
        assertThat(byId.get(highTreLon.getId()).get("slaHours").asLong()).isEqualTo(24L);

        // Các ticket không trễ, đúng biên, đã RESOLVED, hoặc priority lạ không xuất hiện
        assertThat(byId).doesNotContainKeys(highChuaTre.getId(), dungBien.getId(), daResolved.getId(), priorityLa.getId());

        // Toàn bộ mảng sắp theo (hoursOpen - slaHours) giảm dần, bằng nhau thì id tăng dần
        for (int i = 0; i < orderedIds.size() - 1; i++) {
            if (excesses.get(i).equals(excesses.get(i + 1))) {
                assertThat(orderedIds.get(i)).isLessThan(orderedIds.get(i + 1));
            } else {
                assertThat(excesses.get(i)).isGreaterThan(excesses.get(i + 1));
            }
        }

        // Thứ tự giữa các ticket test tạo ra: tie1 (excess 10, id nhỏ) < tie2 (excess 10, id lớn) < highTreLon (excess 6) < urgentTre (excess 1)
        assertThat(orderedIds.indexOf(tie1.getId())).isLessThan(orderedIds.indexOf(tie2.getId()));
        assertThat(orderedIds.indexOf(tie2.getId())).isLessThan(orderedIds.indexOf(highTreLon.getId()));
        assertThat(orderedIds.indexOf(highTreLon.getId())).isLessThan(orderedIds.indexOf(urgentTre.getId()));
    }

    @Test
    void stats_du4KhoaMoiNhomDungThuTuVaKhopRepository() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        saveTicket("Stats-1", "URGENT", "OPEN", null, now);
        saveTicket("Stats-2", "LOW", "CLOSED", "cs1@helpdesk.vn", now.minusHours(5));

        List<Ticket> all = ticketRepository.findAll();

        String body = mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode root = objectMapper.readTree(body);
        long total = root.get("total").asLong();
        assertThat(total).isEqualTo(all.size());

        JsonNode byStatus = root.get("byStatus");
        List<String> statusKeys = new ArrayList<>();
        byStatus.fieldNames().forEachRemaining(statusKeys::add);
        assertThat(statusKeys).containsExactly("OPEN", "IN_PROGRESS", "RESOLVED", "CLOSED");

        JsonNode byPriority = root.get("byPriority");
        List<String> priorityKeys = new ArrayList<>();
        byPriority.fieldNames().forEachRemaining(priorityKeys::add);
        assertThat(priorityKeys).containsExactly("LOW", "MEDIUM", "HIGH", "URGENT");

        long sumStatus = 0;
        for (String k : statusKeys) {
            long expected = all.stream().filter(t -> k.equals(t.getStatus())).count();
            long actual = byStatus.get(k).asLong();
            assertThat(actual).isEqualTo(expected);
            sumStatus += actual;
        }
        assertThat(sumStatus).isEqualTo(total);

        long sumPriority = 0;
        for (String k : priorityKeys) {
            long expected = all.stream().filter(t -> k.equals(t.getPriority())).count();
            long actual = byPriority.get(k).asLong();
            assertThat(actual).isEqualTo(expected);
            sumPriority += actual;
        }
        assertThat(sumPriority).isEqualTo(total);
    }

    @Test
    void stats_khiKhongCoDuLieuVanDu4KhoaBang0() throws Exception {
        ticketRepository.deleteAll();
        ticketRepository.flush();

        mvc.perform(get("/api/tickets/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.byStatus.OPEN").value(0))
                .andExpect(jsonPath("$.byStatus.IN_PROGRESS").value(0))
                .andExpect(jsonPath("$.byStatus.RESOLVED").value(0))
                .andExpect(jsonPath("$.byStatus.CLOSED").value(0))
                .andExpect(jsonPath("$.byPriority.LOW").value(0))
                .andExpect(jsonPath("$.byPriority.MEDIUM").value(0))
                .andExpect(jsonPath("$.byPriority.HIGH").value(0))
                .andExpect(jsonPath("$.byPriority.URGENT").value(0));
    }
}
