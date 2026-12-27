package com.devarena.integration.model;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** 公共接入协议。动作名称描述应用可以声明的能力，不代表这些能力已通过验收。 */
public record IntegrationContract(int protocolVersion, String manifestPath, String scenarioId,
                                  int scenarioRevision, List<String> supportedCapabilities) {

    public static final String MANIFEST_PATH = "/dev-arena/v1/manifest";
    // 由学员应用主动发送，只在通知延迟演练中要求声明。
    public static final String RESERVATION_NOTIFICATION = "RESERVATION_NOTIFICATION";

    public static IntegrationContract forScenario(String scenarioId, int revision) {
        var capabilities = switch (scenarioId) {
            case "study-room" -> Stream.concat(Arrays.stream(StudyRoomAction.values()).map(Enum::name),
                    Stream.of(RESERVATION_NOTIFICATION)).toList();
            case "tea-shop" -> List.of("QUERY_MENU", "CREATE_ORDER", "QUERY_ORDER", "CANCEL_ORDER");
            default -> List.<String>of();
        };
        return new IntegrationContract(1, MANIFEST_PATH, scenarioId, revision, capabilities);
    }
}
