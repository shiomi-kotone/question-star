package com.wenqu.ai;

import com.wenqu.core.ai.ModelGateway;

/** AI 关闭或没有配置密钥时使用，系统的其他部分感知不到区别（AI-03）。 */
final class UnavailableModelGateway implements ModelGateway {

    private final String reason;

    UnavailableModelGateway(String reason) {
        this.reason = reason;
    }

    String reason() {
        return reason;
    }

    @Override
    public ModelResponse complete(ModelRequest request) {
        throw new ModelUnavailableException(ModelUnavailableException.Kind.NOT_CONFIGURED, reason);
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public String modelName() {
        return null;
    }
}
