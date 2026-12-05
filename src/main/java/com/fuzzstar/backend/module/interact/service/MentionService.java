package com.fuzzstar.backend.module.interact.service;

import com.fuzzstar.backend.module.auth.entity.UserEntity;
import com.fuzzstar.backend.module.auth.mapper.UserMapper;
import com.fuzzstar.backend.module.auth.service.UserService;
import com.fuzzstar.backend.module.notify.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @提及解析。用户名限 ASCII（字母数字下划线连字符），@后连续匹配即可靠定位。
 * 单条内容最多通知 10 人，防刷；自己提及自己不通知；代码块内也会命中，属可接受简化。
 */
@Service
public class MentionService {

    private static final Pattern MENTION =
            Pattern.compile("(?:^|[^A-Za-z0-9_-])@([A-Za-z0-9_-]{3,32})");
    private static final int MAX_MENTIONS = 10;

    private final UserMapper userMapper;
    private final UserService userService;
    private final NotificationService notificationService;

    public MentionService(UserMapper userMapper, UserService userService,
                          NotificationService notificationService) {
        this.userMapper = userMapper;
        this.userService = userService;
        this.notificationService = notificationService;
    }

    /**
     * @param actorId 发出内容的用户
     * @param content 原文（Markdown 原样解析）
     * @param scene   场景描述，如"动态""评论""主题""回复"
     * @param link    跳转链接
     */
    public void notifyMentions(long actorId, String content, String scene, String link) {
        if (!StringUtils.hasText(content)) {
            return;
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        Matcher matcher = MENTION.matcher(content);
        while (matcher.find() && names.size() < MAX_MENTIONS) {
            names.add(matcher.group(1));
        }
        String actorName = null;
        for (String name : names) {
            UserEntity mentioned = userService.getByUsername(name);
            if (mentioned == null || mentioned.getId() == actorId
                    || (mentioned.getStatus() != null && mentioned.getStatus() == UserService.STATUS_BANNED)) {
                continue;
            }
            if (actorName == null) {
                actorName = nicknameOf(actorId);
            }
            notificationService.create(mentioned.getId(), NotificationService.TYPE_MENTION,
                    actorName + " 在" + scene + "中提到了你", link);
        }
    }

    private String nicknameOf(long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            return "有人";
        }
        return StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
    }
}
