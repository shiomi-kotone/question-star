package com.wenqu.fill;

import com.wenqu.common.BusinessException;
import org.springframework.http.HttpStatus;

/**
 * 名额已满（DST-10）。单独一个类型，开始作答的事务遇到它不回滚：入口被筛掉的记录和名单状态要留下来，
 * 概览和渠道对比才算得到这个人，名单上这个人也不能再进来。
 */
public final class QuotaFullException extends BusinessException {

    public QuotaFullException() {
        super(HttpStatus.CONFLICT, "QUOTA_FULL", "这一类填写者的名额已经满了，感谢你的参与");
    }
}
