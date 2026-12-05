package com.fuzzstar.backend.common.sms;

import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import com.fuzzstar.backend.common.properties.SmsbaoProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.regex.Pattern;

/**
 * 短信宝通道实现。
 * 发送接口 GET /sms，f=json 时返回 {"code":0,"msg":...,"data":{"taskId":...}}；
 * 余额接口 GET /query 为文本返回，第一行状态码，第二行"发送条数,剩余条数"。
 */
@Component
public class SmsbaoClient implements SmsSender {

    private static final Pattern CN_PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final int MAX_CONTENT_LENGTH = 500;

    private final RestClient restClient;
    private final SmsbaoProperties props;

    public SmsbaoClient(SmsbaoProperties props, RestClient.Builder builder) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = builder
                .requestFactory(factory)
                .baseUrl(props.apiBaseUrl())
                .build();
    }

    @Override
    public void send(String phone, String content) {
        SmsbaoProperties conf = requireConfig();
        if (phone == null || !CN_PHONE.matcher(phone).matches()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "手机号格式不正确");
        }
        if (!StringUtils.hasText(content)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "短信内容不能为空");
        }
        String text = conf.signature() + content;
        if (text.length() > MAX_CONTENT_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "短信内容过长");
        }

        SendResult result = restClient.get()
                .uri(b -> b.path("/sms")
                        .queryParam("u", conf.username())
                        .queryParam("p", conf.apiKey())
                        .queryParam("m", phone)
                        .queryParam("c", text)
                        .queryParam("f", "json")
                        .build())
                .retrieve()
                .body(SendResult.class);

        if (result == null || result.code() != 0) {
            String msg = result == null ? "空响应" : result.code() + " " + result.msg();
            throw new BizException(ErrorCode.SMS_SEND_FAILED, "短信宝返回: " + msg);
        }
    }

    @Override
    public long remaining() {
        SmsbaoProperties conf = requireConfig();
        String body = restClient.get()
                .uri(b -> b.path("/query")
                        .queryParam("u", conf.username())
                        .queryParam("p", conf.apiKey())
                        .build())
                .retrieve()
                .body(String.class);

        if (body == null || body.isBlank()) {
            throw new BizException(ErrorCode.SMS_SEND_FAILED, "余额查询无响应");
        }
        String[] lines = body.trim().split("\\r?\\n");
        if (!"0".equals(lines[0].trim())) {
            throw new BizException(ErrorCode.SMS_SEND_FAILED, "余额查询失败: " + lines[0]);
        }
        if (lines.length < 2 || !lines[1].contains(",")) {
            return 0;
        }
        return Long.parseLong(lines[1].split(",")[1].trim());
    }

    private SmsbaoProperties requireConfig() {
        if (!StringUtils.hasText(props.username()) || !StringUtils.hasText(props.apiKey())) {
            throw new BizException(ErrorCode.SMS_CONFIG_MISSING,
                    "请通过环境变量 SMS_BAO_USERNAME / SMS_BAO_API_KEY 配置短信宝账号");
        }
        return props;
    }

    record SendResult(int code, String msg, TaskData data) {
        record TaskData(String taskId) {
        }
    }
}
