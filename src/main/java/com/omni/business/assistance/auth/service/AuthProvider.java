package com.omni.business.assistance.auth.service;

import com.omni.business.assistance.auth.model.AuthConfig;
import com.omni.business.assistance.auth.model.AuthTicket;
import com.omni.business.assistance.auth.model.AuthUser;

import java.util.List;
import java.util.Map;

/**
 * 平台认证抽象接口（业务层）。
 *
 * <p>默认实现基于 resources/user/user.json（MD5 密码摘要）。
 * 需要接入 LDAP / OAuth / 统一认证时，实现本接口并替换 Bean 即可，
 * Controller 与页面不依赖具体存储。</p>
 */
public interface AuthProvider {
    /** 登录：成功返回票据，失败返回 null */
    AuthTicket login(String username, String password);

    /** 根据 token 获取当前用户；无效 / 过期返回 null */
    AuthUser current(String token);

    /** 为指定用户签发 token */
    AuthTicket issue(AuthUser user);

    /** 注销 token */
    boolean logout(String token);

    /** 用户列表（不含密码摘要） */
    List<Map<String, Object>> listUsers();

    /** 新增或更新用户；newPassword 为空表示不修改密码 */
    Map<String, Object> saveUser(AuthUser user, String newPassword);

    /** 删除用户 */
    boolean deleteUser(String id);

    /** 角色定义 */
    List<Map<String, Object>> roles();

    /** 认证配置 */
    AuthConfig config();

    /** 保存认证配置 */
    void saveConfig(AuthConfig config);
}
