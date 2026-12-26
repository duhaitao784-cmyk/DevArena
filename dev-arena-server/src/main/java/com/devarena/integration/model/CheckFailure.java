package com.devarena.integration.model;

/** 只向调用方返回受控的错误码和排查提示，避免记录目标服务的原始响应。 */
public enum CheckFailure {

    CONNECTION_FAILED("无法连接学员应用，请检查服务是否已在指定端口启动"),
    CHECK_TIMEOUT("连接检查超时，请检查学员应用的响应时间"),
    REDIRECT_REJECTED("清单地址返回了重定向，请让固定路径直接返回 JSON"),
    HTTP_ERROR("清单接口未返回 HTTP 200，请核对接口路径和访问权限"),
    INVALID_CONTENT_TYPE("清单接口必须返回 application/json"),
    MANIFEST_TOO_LARGE("清单超过 16 KiB，请缩小响应"),
    INVALID_MANIFEST("清单字段不符合协议，请核对字段名称、类型和格式"),
    PROTOCOL_MISMATCH("应用使用的接入协议版本不受支持"),
    SCENARIO_MISMATCH("应用声明的场景与训练项目不一致"),
    REVISION_MISMATCH("应用声明的场景版本与训练项目不一致"),
    INVALID_CAPABILITIES("应用声明了重复或当前场景不支持的能力"),
    APPLICATION_NOT_READY("学员应用尚未就绪，请待应用正常运行后重新检查");

    private final String message;

    CheckFailure(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
