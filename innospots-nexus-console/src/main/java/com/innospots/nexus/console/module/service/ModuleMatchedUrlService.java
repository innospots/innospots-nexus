package com.innospots.nexus.console.module.service;

import java.util.ArrayList;
import java.util.List;

import com.innospots.nexus.console.module.domain.vo.ModuleMatchedUrlVo;
import com.innospots.nexus.core.plugin.contribution.console.ConsoleContributeNode;
import com.innospots.nexus.core.plugin.contribution.console.ConsoleContributionCatalog;

/**
 * 从活动插件贡献中收集模块 URL 匹配声明。
 *
 * <p>只返回声明了 {@code matchedUrls} 的 MODULE；默认空数组不输出。</p>
 */
public final class ModuleMatchedUrlService {

    private final ConsoleContributionCatalog contributionCatalog;

    public ModuleMatchedUrlService(ConsoleContributionCatalog contributionCatalog) {
        this.contributionCatalog = contributionCatalog;
    }

    /**
     * 列出当前活动模块的 URL 匹配声明。
     *
     * @return 不可变列表
     */
    public List<ModuleMatchedUrlVo> list() {
        List<ModuleMatchedUrlVo> result = new ArrayList<>();
        for (ConsoleContributionCatalog.ActiveConsoleContribution active
                : contributionCatalog.activeContributions()) {
            String domainKey = active.contribution().domainKey();
            for (ConsoleContributeNode module : active.contribution().modules()) {
                walk(domainKey, module, result);
            }
        }
        return List.copyOf(result);
    }

    private static void walk(
            String domainKey,
            ConsoleContributeNode node,
            List<ModuleMatchedUrlVo> result
    ) {
        if (node.isModule() && !node.matchedUrls().isEmpty()) {
            result.add(new ModuleMatchedUrlVo(
                    domainKey,
                    node.moduleKey(),
                    node.entryPageKey(),
                    node.matchedUrls()));
        }
        for (ConsoleContributeNode child : node.children()) {
            if (child.isModule()) {
                walk(domainKey, child, result);
            }
        }
    }
}
