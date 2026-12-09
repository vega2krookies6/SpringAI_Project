package dev.first.myspringai.chap08_tool_mcp.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 실습 2 — DB 조회 Tool (우리 시스템 데이터)
 * 슬라이드: S08_ToolCalling과MCP — S8 실습 2 · S9 Tool 보안 위험과 대응
 *
 * ★ 핵심 원칙: "LLM 을 믿지 않는다"
 *   - 권한 검증은 Tool 메서드 안에서 한다 (S9 권한)
 *   - 반환 데이터는 최소화하고 개인정보는 마스킹한다
 *   - 읽기 도구만 노출한다. "주문 취소" 같은 쓰기 도구는 사람 확인 후 실행해야 한다 (S9 부수효과)
 *
 * 실무에서는 SecurityContextHolder 로 인증 주체를 얻지만,
 * 데모에서는 application.properties 의 demo.current-user 로 대체한다.
 */
@Component
public class OrderTools {

    private static final Logger log = LoggerFactory.getLogger(OrderTools.class);

    private static final String MSG_NO_ORDERS = "주문 내역이 없습니다.";
    private static final String MSG_NO_ORDER_ID = "주문번호가 비어 있습니다. 예: ORD-5501";
    private static final String MSG_NOT_MINE = "주문번호 '%s'는 본인의 주문에서 찾을 수 없습니다.";

    private final String currentUser;

    // 데모용 주문 데이터 (Repository 대체): userId -> 주문 목록
    private static final Map<String, List<Order>> ORDER_DB = Map.of(
            "user-1024", List.of(
                    new Order("ORD-5501", "블루투스 키보드", "배송완료", "정*은"),
                    new Order("ORD-5588", "USB-C 허브", "배송중", "정*은")),
            "user-2048", List.of(
                    new Order("ORD-7701", "노트북 거치대", "결제완료", "손*지"))
    );

    public OrderTools(@Value("${demo.current-user}") String currentUser) {
        this.currentUser = currentUser;
    }

    @Tool(description = "현재 로그인한 사용자 본인의 최근 주문 내역과 배송 상태를 조회한다.")
    public String getMyOrders() {
        log.info("[Tool 호출] getMyOrders() - 인증 주체={}", currentUser);

        // ★ 권한 검증: userId 를 파라미터로 받지 않는다. 서버가 아는 인증 주체만 사용
        List<Order> orders = ORDER_DB.getOrDefault(currentUser, List.of());
        if (orders.isEmpty()) {
            return MSG_NO_ORDERS;
        }
        return orders.stream()
                .map(o -> "- [%s] %s : %s".formatted(o.id(), o.product(), o.status()))
                .collect(Collectors.joining("\n"));
    }

    @Tool(description = "주문번호로 특정 주문 1건의 배송 상태를 조회한다. 본인 주문만 조회할 수 있다.")
    public String getOrderStatus(
            @ToolParam(description = "조회할 주문번호. 예: ORD-5501") String orderId) {
        log.info("[Tool 호출] getOrderStatus(orderId={}) - 인증 주체={}", orderId, currentUser);

        // 입력 검증: LLM 이 null·빈 값을 넘길 수 있다 (S9 도구별 입력 검증)
        if (orderId == null || orderId.isBlank()) {
            return MSG_NO_ORDER_ID;
        }

        // ★ 본인 주문 목록 안에서만 찾는다 → 다른 사용자의 주문번호(예: ORD-7701)는 조회 불가 (S9 권한 · 인젝션)
        return ORDER_DB.getOrDefault(currentUser, List.of()).stream()
                .filter(o -> o.id().equalsIgnoreCase(orderId.trim()))
                .findFirst()
                .map(o -> "%s (%s): %s".formatted(o.id(), o.product(), o.status()))
                .orElse(MSG_NOT_MINE.formatted(orderId));
    }

    /**
     * 주문 레코드.
     * maskedReceiver(수령인)는 저장만 하고 Tool 반환값에는 넣지 않는다.
     * → 답변에 필요 없는 개인정보는 LLM 에 보내지 않는다 (반환 데이터 최소화, S9)
     */
    private record Order(String id, String product, String status, String maskedReceiver) {}
}
