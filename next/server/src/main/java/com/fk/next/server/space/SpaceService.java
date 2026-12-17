package com.fk.next.server.space;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 空间权限服务(M1-E):READ < WRITE < ADMIN 层级校验;系统角色 ADMIN(fk_user.role)
 * 对全部空间隐式 ADMIN(沿 2.x"本地管理员兜底")。
 * Controller 经 {@link #actor(HttpServletRequest)} 取身份,经 require* 校验。
 */
@Service
public class SpaceService {

    private final SpaceRepository spaces;

    public SpaceService(SpaceRepository spaces) {
        this.spaces = spaces;
    }

    public record Actor(long userId, String username, boolean systemAdmin, String apiScope) {}

    public Actor actor(HttpServletRequest request) {
        Object uid = request.getAttribute("userId");
        Object name = request.getAttribute("username");
        Object role = request.getAttribute("role");
        Object scope = request.getAttribute("apiKeyScope");
        return new Actor(uid == null ? -1 : ((Number) uid).longValue(),
                name == null ? "unknown" : String.valueOf(name),
                "ADMIN".equals(String.valueOf(role)),
                scope == null ? null : String.valueOf(scope));
    }

    /** 有效角色:系统 ADMIN 隐式空间 ADMIN;API Key 按 scope 全空间 READ/WRITE;否则成员角色 */
    public String effectiveRole(String spaceId, Actor actor) {
        if (actor.systemAdmin()) return SpaceRepository.ROLE_ADMIN;
        if (actor.apiScope() != null) {
            return "WRITE".equals(actor.apiScope()) ? SpaceRepository.ROLE_WRITE : SpaceRepository.ROLE_READ;
        }
        return spaces.roleOf(spaceId, actor.userId());
    }

    public void require(String spaceId, Actor actor, String minRole) {
        String role = effectiveRole(spaceId, actor);
        if (role == null || rank(role) < rank(minRole)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "space " + spaceId + " requires " + minRole + ", current=" + role);
        }
    }

    public void requireRead(String spaceId, Actor actor) { require(spaceId, actor, SpaceRepository.ROLE_READ); }
    public void requireWrite(String spaceId, Actor actor) { require(spaceId, actor, SpaceRepository.ROLE_WRITE); }
    public void requireAdmin(String spaceId, Actor actor) { require(spaceId, actor, SpaceRepository.ROLE_ADMIN); }

    public List<SpaceRepository.Space> listFor(Actor actor) {
        return spaces.listForUser(actor.userId(), actor.systemAdmin());
    }

    public Map<String, Object> view(SpaceRepository.Space s, String role) {
        return Map.of("id", s.id(), "name", s.name(),
                "description", s.description() == null ? "" : s.description(),
                "role", role == null ? "" : role);
    }

    private int rank(String role) {
        return switch (role) {
            case SpaceRepository.ROLE_READ -> 1;
            case SpaceRepository.ROLE_WRITE -> 2;
            case SpaceRepository.ROLE_ADMIN -> 3;
            default -> 0;
        };
    }
}
