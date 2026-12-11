package org.leon.practicemodule.oj.pojo;

import lombok.Data;

import java.io.Serializable;

/** 提交请求体。language 缺省按 python3 处理。 */
@Data
public class OjSubmitReq implements Serializable {

    private Long problemId;

    /** python3 / c，为空时取 python3 */
    private String language;

    private String sourceCode;
}
