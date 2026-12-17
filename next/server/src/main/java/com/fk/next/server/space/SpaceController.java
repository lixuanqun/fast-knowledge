package com.fk.next.server.space;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 空间管理端点(M1-E,M0 表"空间 CRUD + 成员权限"缺口):
 *   GET    /api/spaces                          我可见的空间(系统 ADMIN 见全部)+ 我的角色
 *   POST   /api/spaces                          建空间(创建者自动 ADMIN)
 *   GET    /api/spaces/{id}/members             成员列表(READ)
 *   POST   /api/spaces/{id}/members             加成员/改角色(ADMIN){username, role}
 *   DELETE /api/spaces/{id}/members/{userId}    移除成员(ADMIN)
 */
@RestController
@RequestMapping("/api/spaces")
public class SpaceController {

    private final SpaceRepository spaces;
    private final SpaceService service;

    public SpaceController(SpaceRepository spaces, SpaceService service) {
        this.spaces = spaces;
        this.service = service;
    }

    @GetMapping
    public List<Map<String, Object>> list(HttpServletRequest request) {
        SpaceService.Actor actor = service.actor(request);
        return service.listFor(actor).stream()
                .map(s -> service.view(s, service.effectiveRole(s.id(), actor)))
                .toList();
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String name = body.getOrDefault("name", "").strip();
        if (name.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name is required");
        SpaceService.Actor actor = service.actor(request);
        SpaceRepository.Space space = spaces.create(name, body.get("description"));
        spaces.addMember(space.id(), actor.userId(), SpaceRepository.ROLE_ADMIN);
        return service.view(space, SpaceRepository.ROLE_ADMIN);
    }

    @GetMapping("/{id}/members")
    public List<SpaceRepository.Member> members(@PathVariable String id, HttpServletRequest request) {
        service.requireRead(id, service.actor(request));
        return spaces.members(id);
    }

    @PostMapping("/{id}/members")
    public List<SpaceRepository.Member> addMember(@PathVariable String id,
                                                  @RequestBody Map<String, String> body,
                                                  HttpServletRequest request) {
        service.requireAdmin(id, service.actor(request));
        String username = body.getOrDefault("username", "").strip();
        String role = body.getOrDefault("role", SpaceRepository.ROLE_READ);
        if (!List.of(SpaceRepository.ROLE_READ, SpaceRepository.ROLE_WRITE, SpaceRepository.ROLE_ADMIN)
                .contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid role: " + role);
        }
        long userId = spaces.userIdByName(username);
        if (userId < 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "user not found: " + username);
        spaces.addMember(id, userId, role);
        return spaces.members(id);
    }

    @DeleteMapping("/{id}/members/{userId}")
    public List<SpaceRepository.Member> removeMember(@PathVariable String id, @PathVariable long userId,
                                                     HttpServletRequest request) {
        service.requireAdmin(id, service.actor(request));
        spaces.removeMember(id, userId);
        return spaces.members(id);
    }
}
