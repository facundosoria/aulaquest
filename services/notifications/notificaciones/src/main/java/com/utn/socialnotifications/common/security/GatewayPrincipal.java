package com.utn.socialnotifications.common.security;

public record GatewayPrincipal(String type, String subjectId) {

    public boolean isService() {
        return "service".equals(type);
    }

    public boolean isUser() {
        return "user".equals(type);
    }
}
