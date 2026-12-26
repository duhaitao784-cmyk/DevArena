package com.devarena.integration.model;

import java.util.List;

/** 公共接入协议。动作名称描述应用可以声明的能力，不代表这些能力已通过验收。 */
public record IntegrationContract(int protocolVersion, String manifestPath, String scenarioId,
                                  int scenarioRevision, List<String> supportedCapabilities) {

    public static final String MANIFEST_PATH = "/dev-arena/v1/manifest";

    public static IntegrationContract forScenario(String scenarioId, int revision) {
        var capabilities = switch (scenarioId) {
            case "study-room" -> List.of("QUERY_AVAILABLE_SEATS", "CREATE_RESERVATION",
                    "QUERY_RESERVATION", "CANCEL_RESERVATION");
            case "tea-shop" -> List.of("QUERY_MENU", "CREATE_ORDER", "QUERY_ORDER", "CANCEL_ORDER");
            default -> List.<String>of();
        };
        return new IntegrationContract(1, MANIFEST_PATH, scenarioId, revision, capabilities);
    }
}
