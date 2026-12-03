package com.innospots.nexus.sample.spring.platform.config;

import java.util.Map;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;

import org.springframework.context.annotation.Configuration;

import com.innospots.nexus.ai.mcp.invoke.McpOperationRegistry;
import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.sample.platform.console.announcement.service.ConsoleAnnouncementService;
import com.innospots.nexus.sample.platform.core.announcement.domain.enums.AnnouncementStatus;
import com.innospots.nexus.sample.platform.core.announcement.domain.request.AnnouncementCreateRequest;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementListVo;

/**
 * 示例公告的 MCP 工具实现注册。
 *
 * <p>{@code @McpTool} 只声明“可暴露”；真正的调用目标必须在此显式注册，
 * 未注册的工具在 {@code tools/call} 返回 {@code Tool is not wired}。</p>
 *
 * <p>工具名须与 {@code @McpTool#name} 一致。实现内部直接调用领域 service，
 * 授权仍由 MCP 外层准入与 endpoint 过滤器负责。</p>
 *
 * <p>返回值必须与 {@code @McpTool} 所在方法的返回类型一致：列表工具声明为
 * {@code R<AnnouncementListVo>}，因此这里也返回 {@link AnnouncementListVo} 而不是裸
 * {@code List}。裸数组会让 {@code structuredContent} 不是 JSON object 而被丢弃，
 * 模型只能拿到一段转义后的 JSON 字符串。</p>
 *
 * @author Smars
 * @date 2026/12/01
 */
@Configuration
@RequiredArgsConstructor
public class SampleAnnouncementMcpConfiguration {

    private final McpOperationRegistry mcpOperationRegistry;

    private final ConsoleAnnouncementService consoleAnnouncementService;

    /**
     * 在容器初始化完成后注册工具实现，避免与注册表 Bean 的构造顺序形成循环。
     */
    @PostConstruct
    void registerTools() {
        mcpOperationRegistry.register(
                "sample_announcement_list",
                (context, arguments) -> R.ok(
                        AnnouncementListVo.of(
                                consoleAnnouncementService.listByStatus(status(arguments)))));
        mcpOperationRegistry.register(
                "sample_announcement_publish",
                (context, arguments) -> R.ok(consoleAnnouncementService.publish(toCreateRequest(arguments))));
    }

    /**
     * 把 MCP 入参映射为领域请求对象。
     *
     * @param arguments 工具参数
     * @return 创建请求
     */
    private static AnnouncementCreateRequest toCreateRequest(Map<String, Object> arguments) {
        return new AnnouncementCreateRequest(
                text(arguments, "title"),
                text(arguments, "body"));
    }

    /**
     * 解析可选的状态过滤参数；非法值按“不过滤”处理，避免模型笔误导致整次调用失败。
     *
     * @param arguments 工具参数
     * @return 状态枚举；缺省或无法识别时为 {@code null}
     */
    private static AnnouncementStatus status(Map<String, Object> arguments) {
        String raw = text(arguments, "status");
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return AnnouncementStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String text(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        return value == null ? null : String.valueOf(value);
    }
}
