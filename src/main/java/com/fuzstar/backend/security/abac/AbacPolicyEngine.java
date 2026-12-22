package com.fuzstar.backend.security.abac;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.identity.mapper.UserBlockMapper;
import com.fuzstar.backend.social.mapper.UserFollowMapper;
import org.springframework.stereotype.Service;

@Service
public class AbacPolicyEngine {

    private final UserBlockMapper blockMapper;
    private final UserFollowMapper followMapper;

    public AbacPolicyEngine(UserBlockMapper blockMapper, UserFollowMapper followMapper) {
        this.blockMapper = blockMapper;
        this.followMapper = followMapper;
    }

    public boolean canView(Long viewerId, String viewerRole, Long ownerId, String visibility, String moderationStatus) {
        if (viewerId != null && viewerId.equals(ownerId)) {
            return true;
        }
        if ("ADMIN".equals(viewerRole) || "MODERATOR".equals(viewerRole)) {
            return true;
        }
        if (moderationStatus != null && !"APPROVED".equals(moderationStatus)) {
            return false;
        }
        if (viewerId != null && blockMapper.isBlockedEitherWay(viewerId, ownerId)) {
            return false;
        }
        if ("PUBLIC".equals(visibility)) {
            return true;
        }
        if ("PRIVATE".equals(visibility)) {
            return false;
        }
        if ("FOLLOWERS_ONLY".equals(visibility)) {
            return viewerId != null && followMapper.isFollowing(viewerId, ownerId);
        }
        // Unknown or malformed visibility values must fail closed.
        return false;
    }

    public void assertCanView(Long viewerId, String viewerRole, Long ownerId, String visibility, String moderationStatus) {
        if (!canView(viewerId, viewerRole, ownerId, visibility, moderationStatus)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Not allowed to view this resource");
        }
    }

    public void assertNotBlocked(Long userA, Long userB) {
        if (userA != null && userB != null && !userA.equals(userB) && blockMapper.isBlockedEitherWay(userA, userB)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Interaction blocked by user privacy settings");
        }
    }
}
