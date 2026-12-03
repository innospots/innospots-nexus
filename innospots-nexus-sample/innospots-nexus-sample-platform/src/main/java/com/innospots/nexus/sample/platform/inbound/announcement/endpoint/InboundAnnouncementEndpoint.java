package com.innospots.nexus.sample.platform.inbound.announcement.endpoint;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import com.innospots.nexus.base.domain.response.R;
import com.innospots.nexus.sample.platform.core.announcement.domain.vo.AnnouncementListVo;

/**
 * 对外公告只读 API。
 *
 * @author Smars
 * @date 2026/09/26
 */
@Path("/platform/api/sample/announcements")
@Produces(MediaType.APPLICATION_JSON)
public interface InboundAnnouncementEndpoint {

    /**
     * 返回已发布公告列表。
     *
     * @return 公告列表视图
     */
    @GET
    R<AnnouncementListVo> listPublished();
}
