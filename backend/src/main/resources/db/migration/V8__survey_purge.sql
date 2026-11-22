-- 彻底删除（MGT-16）。问卷、版本、答卷、投放和动态删掉以后只留这两张表：
-- survey_purge 是删除记录，证明删过、删了多少；purged_receipt 让领过回执码的填写者查询时得到“已彻底删除”的答复。

CREATE TABLE survey_purge (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    survey_id  BIGINT       NOT NULL COMMENT '被删问卷原来的编号，问卷行已经不在了',
    owner_id   BIGINT       NOT NULL COMMENT '问卷的创建者',
    purged_by  BIGINT       NOT NULL COMMENT '执行删除的账号',
    title      VARCHAR(200) NOT NULL,
    counts     JSON         NOT NULL COMMENT '删掉和留下的数量，见 core.purge.PurgePolicy.Counts',
    created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_purge_survey (survey_id),
    KEY idx_purge_owner (owner_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '问卷删除记录';

CREATE TABLE purged_receipt (
    receipt_hash CHAR(64) NOT NULL COMMENT '回执码哈希，和 response.receipt_hash 同一算法，不含答案',
    purge_id     BIGINT   NOT NULL,
    PRIMARY KEY (receipt_hash, purge_id),
    CONSTRAINT fk_purged_receipt_purge FOREIGN KEY (purge_id) REFERENCES survey_purge (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '已删除问卷的回执码哈希';
