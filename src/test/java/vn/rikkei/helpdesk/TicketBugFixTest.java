package vn.rikkei.helpdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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
class TicketBugFixTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TicketRepository ticketRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private Ticket createTicket(String subject, String status, LocalDateTime createdAt) {
        Ticket t = new Ticket();
        t.setCustomerEmail("tester@example.com");
        t.setSubject(subject);
        t.setBody("Nội dung kiểm thử cho " + subject);
        t.setPriority("MEDIUM");
        t.setStatus(status);
        t.setCreatedAt(createdAt);
        return ticketRepository.saveAndFlush(t);
    }

    @Test
    void b1_danhSachSapXepCreatedAtGiamDanRoiIdGiamDan() throws Exception {
        LocalDateTime base = LocalDateTime.now().withNano(0).plusDays(1);
        Ticket cu = createTicket("B1-cu", "OPEN", base);
        Ticket cungGio1 = createTicket("B1-cung-gio-1", "OPEN", base.plusHours(2));
        Ticket cungGio2 = createTicket("B1-cung-gio-2", "OPEN", base.plusHours(2));
        assertThat(cungGio2.getId()).isGreaterThan(cungGio1.getId());

        String body = mvc.perform(get("/api/tickets").param("size", "50"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode content = objectMapper.readTree(body).get("content");
        assertThat(content.isArray()).isTrue();
        assertThat(content.size()).isGreaterThanOrEqualTo(3);

        List<Long> ids = new ArrayList<>();
        List<LocalDateTime> createdAts = new ArrayList<>();
        for (JsonNode item : content) {
            ids.add(item.get("id").asLong());
            createdAts.add(LocalDateTime.parse(item.get("createdAt").asText()));
        }

        // Kiểm tra toàn bộ danh sách giảm dần theo createdAt, bằng nhau thì id giảm dần
        for (int i = 0; i < ids.size() - 1; i++) {
            LocalDateTime curTime = createdAts.get(i);
            LocalDateTime nextTime = createdAts.get(i + 1);
            if (curTime.equals(nextTime)) {
                assertThat(ids.get(i))
                        .as("Cùng createdAt=%s thì id phải giảm dần", curTime)
                        .isGreaterThan(ids.get(i + 1));
            } else {
                assertThat(curTime)
                        .as("createdAt tại vị trí %d phải sau vị trí %d", i, i + 1)
                        .isAfter(nextTime);
            }
        }

        int idxCungGio2 = ids.indexOf(cungGio2.getId());
        int idxCungGio1 = ids.indexOf(cungGio1.getId());
        int idxCu = ids.indexOf(cu.getId());
        assertThat(idxCungGio2).isGreaterThanOrEqualTo(0);
        assertThat(idxCungGio1).isGreaterThan(idxCungGio2);
        assertThat(idxCu).isGreaterThan(idxCungGio1);
    }

    @Test
    void b2_chuyenTrangThaiChiChoPhepTheoDacTa() throws Exception {
        Ticket t = createTicket("B2-transition", "OPEN", LocalDateTime.now().withNano(0));
        String url = "/api/tickets/" + t.getId() + "/status";

        // OPEN -> CLOSED không được phép
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"))
                .andExpect(jsonPath("$.path").value(url));

        // Các bước hợp lệ: OPEN -> IN_PROGRESS -> RESOLVED -> IN_PROGRESS -> RESOLVED -> CLOSED
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"));

        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        // CLOSED -> IN_PROGRESS không được phép
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_TRANSITION"))
                .andExpect(jsonPath("$.path").value(url));
    }

    @Test
    void b3_resolvedAtDuocGanKhiSangResolvedXoaKhiMoLaiVaGiuNguyenKhiClosed() throws Exception {
        Ticket t = createTicket("B3-resolved-at", "OPEN", LocalDateTime.now().withNano(0));
        String url = "/api/tickets/" + t.getId() + "/status";

        // OPEN -> IN_PROGRESS: resolvedAt vẫn null
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()));

        // IN_PROGRESS -> RESOLVED: resolvedAt != null
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").value(notNullValue()));

        // RESOLVED -> IN_PROGRESS (mở lại): resolvedAt == null
        mvc.perform(patch(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").value(nullValue()));

        // RESOLVED -> CLOSED: không đụng vào resolvedAt
        Ticket daGiaiQuyet = createTicket("B3-giu-resolved-at", "RESOLVED", LocalDateTime.now().withNano(0).minusHours(10));
        LocalDateTime mocCu = LocalDateTime.now().withNano(0).minusHours(3);
        daGiaiQuyet.setResolvedAt(mocCu);
        ticketRepository.saveAndFlush(daGiaiQuyet);

        String closeBody = mvc.perform(patch("/api/tickets/" + daGiaiQuyet.getId() + "/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        LocalDateTime resolvedSauKhiClose = LocalDateTime.parse(objectMapper.readTree(closeBody).get("resolvedAt").asText());
        assertThat(resolvedSauKhiClose).isEqualTo(mocCu);
    }
}
