package com.innospots.nexus.console.module.endpoint;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.console.config.ConsoleConstant;
import com.innospots.nexus.console.module.domain.vo.ModuleMatchedUrlVo;
import com.innospots.nexus.console.module.service.ModuleMatchedUrlService;
import com.innospots.nexus.core.endpoint.grant.EndpointGrant;
import com.innospots.nexus.core.endpoint.grant.EndpointGrantAction;

/**
 * 公开模块 URL 匹配声明，供 BFF 在转发前判断 URL 所属模块。
 */
@Path(ConsoleConstant.PUBLIC_API_PREFIX + "/module-matched-urls")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Module", description = "模块 URL 匹配声明")
public final class ModuleMatchedUrlEndpoint {

    private final ModuleMatchedUrlService service;

    public ModuleMatchedUrlEndpoint(ModuleMatchedUrlService service) {
        this.service = service;
    }

    @GET
    @EndpointGrant(
            action = EndpointGrantAction.READ,
            name = "module.matched-urls",
            recordArgs = false,
            auditLog = false,
            ignoreAuth = true,
            ignorePermission = true)
    @Operation(operationId = "moduleMatchedUrls", summary = "模块 URL 匹配声明")
    public R<List<ModuleMatchedUrlVo>> list() {
        return R.ok(service.list());
    }
}
