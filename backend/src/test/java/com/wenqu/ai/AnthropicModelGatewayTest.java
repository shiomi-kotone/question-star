package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.anthropic.core.JsonValue;
import com.anthropic.core.http.Headers;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicRetryableException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.NotFoundException;
import com.anthropic.errors.OverloadedException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.errors.UnprocessableEntityException;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AI-03：Claude SDK 的异常映射到失败分类，决定能不能切到备用模型。不发请求。 */
class AnthropicModelGatewayTest {

    private static final Headers HEADERS = Headers.builder().build();
    private static final JsonValue BODY = JsonValue.from(Map.of());

    @Test
    void serviceErrorsFollowStatusCodes() {
        assertEquals(Kind.QUOTA, AnthropicModelGateway.kindOf(RateLimitException.builder().headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.OVERLOADED, AnthropicModelGateway.kindOf(OverloadedException.builder().statusCode(529).headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.OVERLOADED, AnthropicModelGateway.kindOf(InternalServerException.builder().statusCode(500).headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.AUTH, AnthropicModelGateway.kindOf(UnauthorizedException.builder().headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.AUTH, AnthropicModelGateway.kindOf(PermissionDeniedException.builder().headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.NOT_FOUND, AnthropicModelGateway.kindOf(NotFoundException.builder().headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.BAD_REQUEST, AnthropicModelGateway.kindOf(BadRequestException.builder().headers(HEADERS).body(BODY).build()));
        assertEquals(Kind.BAD_REQUEST, AnthropicModelGateway.kindOf(UnprocessableEntityException.builder().headers(HEADERS).body(BODY).build()));
    }

    @Test
    void transportErrors() {
        assertEquals(Kind.TIMEOUT, AnthropicModelGateway.kindOf(new AnthropicIoException("Request failed", new SocketTimeoutException("timeout"))));
        assertEquals(Kind.NETWORK, AnthropicModelGateway.kindOf(new AnthropicIoException("Request failed", new ConnectException("refused"))));
        assertEquals(Kind.NETWORK, AnthropicModelGateway.kindOf(new AnthropicRetryableException("stream broke")));
        assertEquals(Kind.OTHER, AnthropicModelGateway.kindOf(new AnthropicInvalidDataException("bad json")));
    }
}
