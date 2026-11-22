package com.wenqu.core.ai;

import com.wenqu.core.privacy.PersonalInfo;
import java.time.Duration;

/** 模型接入的端口（AI-01）。业务只依赖这个接口，换模型服务只要换实现，测试用假实现。 */
public interface ModelGateway {

    /** 模型不可用时抛 ModelUnavailableException，调用方据此降级（AI-03）。 */
    ModelResponse complete(ModelRequest request);

    /** 是否配置了可用的模型。 */
    boolean available();

    /** 当前使用的模型名称，用于显示。来源记录要用 ModelResponse.model()，那才是实际回答的模型。 */
    String modelName();

    /** 主模型失败时改用的备用模型名称，没有备用时为 null。 */
    default String fallbackModelName() {
        return null;
    }

    enum Effort { LOW, MEDIUM, HIGH }

    /**
     * @param feature 功能名，写进调用记录
     * @param promptVersion 提示词版本（AI-06）
     * @param jsonSchema 要求返回的 JSON Schema，为空时返回普通文本
     * @param firstAttemptTimeout 首选模型那一次调用的超时上限，只能比网关配置的短；为 null 时用网关配置。
     *     要快速回应的功能（访谈追问）用它给主模型设上限，主模型卡住时还有时间切到备用模型；切到备用后不再限制，由调用方的总时限兜底
     */
    /**
     * 发送前脱敏（AI-08）：user 是要发给模型的材料，构造时就把邮箱、手机号、长串号码换成占位符（{@link PersonalInfo}），
     * redactions 累计换掉了几处。放在构造里而不是某个网关装饰器里，是为了不管请求经过哪个网关实现（包括测试里的假网关）都绕不过去。
     * system 和 jsonSchema 是项目自己写的提示词，不处理。
     */
    record ModelRequest(String feature, String promptVersion, String system, String user, String jsonSchema, Effort effort, int maxTokens,
            Duration firstAttemptTimeout, int redactions) {

        public ModelRequest {
            PersonalInfo.Redaction redaction = PersonalInfo.redact(user);
            user = redaction.text();
            redactions = redactions + redaction.total();
        }

        public ModelRequest(String feature, String promptVersion, String system, String user, String jsonSchema, Effort effort, int maxTokens,
                Duration firstAttemptTimeout) {
            this(feature, promptVersion, system, user, jsonSchema, effort, maxTokens, firstAttemptTimeout, 0);
        }

        public ModelRequest(String feature, String promptVersion, String system, String user, String jsonSchema, Effort effort, int maxTokens) {
            this(feature, promptVersion, system, user, jsonSchema, effort, maxTokens, null, 0);
        }

        /** 网关配置的超时和 firstAttemptTimeout 取较短的一个。 */
        public Duration timeoutWithin(Duration configured) {
            return firstAttemptTimeout == null || firstAttemptTimeout.compareTo(configured) >= 0 ? configured : firstAttemptTimeout;
        }

        /** 交给备用模型的请求：去掉首选模型的超时上限。 */
        public ModelRequest withoutFirstAttemptTimeout() {
            return firstAttemptTimeout == null ? this : new ModelRequest(feature, promptVersion, system, user, jsonSchema, effort, maxTokens, null, redactions);
        }
    }

    /** model 是服务端报告的实际回答的模型。 */
    record ModelResponse(String text, String model, long inputTokens, long outputTokens) {
    }

    class ModelUnavailableException extends RuntimeException {

        /** 失败原因的分类，决定能不能换备用模型再试。 */
        public enum Kind {
            NOT_CONFIGURED, QUOTA, OVERLOADED, NETWORK, TIMEOUT, AUTH, NOT_FOUND, BAD_REQUEST, REFUSED, TRUNCATED, CANCELLED, OTHER;

            /**
             * 请求本身有问题、被拒答或超长截断时，换个模型多半还是一样，不切换。
             * CANCELLED 是调用方已经不要结果了（线程被中断，如访谈追问超时），再调备用模型只会白花钱。
             */
            public boolean fallbackAllowed() {
                return this != BAD_REQUEST && this != REFUSED && this != TRUNCATED && this != CANCELLED;
            }

            /** 按 HTTP 状态码分类，两个适配器共用。 */
            public static Kind ofHttpStatus(int status) {
                return switch (status) {
                    case 400, 422 -> BAD_REQUEST;
                    case 401, 403 -> AUTH;
                    case 404 -> NOT_FOUND;
                    case 408 -> TIMEOUT;
                    case 429 -> QUOTA;
                    default -> status >= 500 ? OVERLOADED : OTHER;
                };
            }
        }

        private final Kind kind;

        public ModelUnavailableException(String message) {
            this(Kind.OTHER, message);
        }

        public ModelUnavailableException(String message, Throwable cause) {
            this(Kind.OTHER, message, cause);
        }

        public ModelUnavailableException(Kind kind, String message) {
            super(message);
            this.kind = kind == null ? Kind.OTHER : kind;
        }

        public ModelUnavailableException(Kind kind, String message, Throwable cause) {
            super(message, cause);
            this.kind = kind == null ? Kind.OTHER : kind;
        }

        public Kind kind() {
            return kind;
        }

        public boolean fallbackAllowed() {
            return kind.fallbackAllowed();
        }
    }
}
