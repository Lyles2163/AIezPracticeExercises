# Word 实验报告代码解析自动插入实现流程与使用文档

## 1. 概述与适用场景

在撰写数据库、编程类实验报告（`.docx` 格式）时，通常会在文档中粘贴大量**代码截图**与**运行结果截图**。若需在每张代码截图的正下方逐一补充“代码解析”，手动在 Word 中调整段落、字体与排版既耗时又容易打乱原有表格格式。

本文档介绍了一套基于 **Python (`python-docx` + OOXML)** 的自动化处理流程与使用方法，能够实现：
- 自动探测 Word 文档（含表格单元格内部）的段落与图片分布；
- 在每张代码截图正下方精准插入格式统一（字体、字号、颜色、行距一致）的**代码解析**；
- 自动拆分“代码图与结果图并排在同一行”的段落，统一排版为 **`代码截图 → 代码解析 → 运行结果截图`**；
- 操作前自动备份原文件，操作后自动校验图片数量，确保 **100% 保留原有图片与表格样式**。

---

## 2. 整体实现流程

```mermaid
flowchart TD
    A["1. 备份原 .docx 文件"] --> B["2. 探测文档结构\n定位目标表格/单元格/段落索引"]
    B --> C["3. 识别每道题的图片布局\n区分单图段落与双图并排段落"]
    C --> D["4. 配置段落索引与解析文本映射表 EDITS"]
    D --> E["5. 倒序遍历索引执行写入"]
    E --> F{"段落模式判断"}
    F -- "单图段落 (after)" --> G["在当前段落后插入\n带样式的 w:p 解析段落"]
    F -- "双图并排 (split)" --> H["保留代码图 run\n插入解析段落\n将结果图 run 移至新段落"]
    G --> I["6. 保存文档"]
    H --> I
    I --> J["7. 重新加载校验\n比对图片总数与插入段落数"]
```

---

## 3. 核心技术原理与难点处理

### 3.1 定位表格单元格内的段落
标准实验报告（如高校统一模板）的“实验过程与结果”通常位于某个大表格的单元格内，而不是文档顶层的 `doc.paragraphs`。因此必须先定位到具体表格与单元格（例如 `doc.tables[1].rows[3].cells[0]`），再遍历 `cell.paragraphs`。

### 3.2 识别段落内的图片位置
Word 中的现代嵌入图片在底层 OOXML 中表示为 `<w:r>` 节点下的 `<a:blip>` 元素。通过遍历每个段落的所有 `run` 并查找 `.//a:blip`，可以精准判断：
- 某段落是否包含图片；
- 同一段落中是否并排了多张图片（如 `imgs=['r1(blip=1)', 'r2(blip=1)']`）。

### 3.3 同段双图拆分（关键技巧）
当“代码截图”和“结果截图”被粘贴在同一个段落里时，直接在该段落下方插入文字会导致解析出现在结果图下面。解决方法是直接操作底层 `lxml` 元素：
1. 在原 `<w:p>` 中找到第 2 张图片所在的 `<w:r>` 节点；
2. 在原 `<w:p>` 后面紧跟插入新的“代码解析” `<w:p>`；
3. 再新建一个 `<w:p>`（复制原段落的 `<w:pPr>` 属性），将原段落中从第 2 张图片开始的所有节点依次 `remove` 并 `append` 到新段落中；
4. 整个过程不重新编码图片，零失真且保留原始图片尺寸与关系 ID（`rId`）。

### 3.4 倒序批量修改，避免索引漂移
由于向 XML 中插入新段落会改变后续段落的下标位置，因此必须：
1. 先快照保存原始段落列表：`paras = list(cell.paragraphs)`；
2. 对映射表按索引**从大到小**排序（`sorted(EDITS.keys(), reverse=True)`）依次执行插入或拆分。

### 3.5 中文字体与样式规范设置
在 OOXML 中单独设置 `ascii` 字体对中文无效，必须同时配置 `w:eastAsia`（如 `宋体`）以及 `w:ascii`/`w:hAnsi`（如 `Times New Roman`），字号通过 `w:sz` 以半磅为单位设置（例如五号字 `10.5pt` 对应 `val="21"`）。

---

## 4. 使用方法（分步指南）

### 4.1 环境准备

确保本机已安装 Python 3 及 `python-docx` 库：

```bash
pip install python-docx
```

> **注意**：执行脚本前，请先**关闭** Word / WPS 中正在打开的目标 `.docx` 文件，否则保存时会触发 `PermissionError`。

---

### 4.2 第一步：探测文档表格与段落索引

运行以下探测脚本，查看文档包含哪些表格以及目标单元格中每个段落的索引和图片分布：

```python
import docx
from docx.oxml.ns import qn

DOC_PATH = r"C:\path\to\你的实验报告.docx"
doc = docx.Document(DOC_PATH)

# 1. 查看所有表格概览
for ti, t in enumerate(doc.tables):
    print(f"Table {ti}: rows={len(t.rows)}, cols={len(t.columns)}")
    for ri, row in enumerate(t.rows):
        preview = row.cells[0].text.strip().replace("\n", " ")[:40]
        print(f"  Row {ri}: {preview}")

# 2. 定位到实验过程所在单元格（按实际情况调整 table/row/cell 下标）
cell = doc.tables[1].rows[3].cells[0]
print("\nTotal paragraphs in target cell:", len(cell.paragraphs))

for pi, p in enumerate(cell.paragraphs):
    imgs = []
    for ri, r in enumerate(p.runs):
        blips = r._element.findall(".//" + qn("a:blip"))
        if blips:
            imgs.append(f"r{ri}(blip={len(blips)})")
    txt = p.text.strip().replace("\n", " ")
    if txt or imgs:
        print(f"P{pi:03d}: imgs={imgs} | txt={txt[:80]}")
```

运行后会输出类似如下的结构清单：
```text
P020: imgs=[] | txt=1. 查询所有图书的基本信息
P021: imgs=['r0(blip=1)'] | txt=
P022: imgs=['r0(blip=1)'] | txt=
...
P044: imgs=['r1(blip=1)', 'r2(blip=1)'] | txt=
```
据此即可清晰分辨：
- `P021` 是单图代码段落 → 使用 `'after'` 模式；
- `P044` 是代码图与结果图并排段落 → 使用 `'split'` 模式。

---

### 4.3 第二步：配置解析内容并执行批量写入

创建脚本（如 `add_analysis.py`），按第一步查到的段落索引填写 `EDITS` 字典并运行：

```python
import copy
import shutil
import docx
from docx.oxml import OxmlElement
from docx.oxml.ns import qn

SRC = r"C:\path\to\你的实验报告.docx"
BACKUP = r"C:\path\to\backup_实验报告.docx"

# 1. 自动备份原文件
shutil.copy2(SRC, BACKUP)
doc = docx.Document(SRC)
cell = doc.tables[1].rows[3].cells[0]

orig_img_count = sum(
    len(p._element.findall(".//" + qn("a:blip")))
    for p in cell.paragraphs
)

def insert_paragraph_after(p_elem, label: str, text: str):
    """在指定段落元素后插入带样式的代码解析段落"""
    new_p = OxmlElement("w:p")

    # 设置段前/段后间距与行距
    pPr = OxmlElement("w:pPr")
    spacing = OxmlElement("w:spacing")
    spacing.set(qn("w:before"), "60")
    spacing.set(qn("w:after"), "100")
    spacing.set(qn("w:line"), "280")
    spacing.set(qn("w:lineRule"), "auto")
    pPr.append(spacing)
    new_p.append(pPr)

    def make_run(content: str, bold: bool = False, color_hex: str = None):
        r = OxmlElement("w:r")
        rPr = OxmlElement("w:rPr")

        rFonts = OxmlElement("w:rFonts")
        rFonts.set(qn("w:ascii"), "Times New Roman")
        rFonts.set(qn("w:hAnsi"), "Times New Roman")
        rFonts.set(qn("w:eastAsia"), "宋体")
        rPr.append(rFonts)

        if bold:
            rPr.append(OxmlElement("w:b"))

        # 五号字 = 10.5pt = 21 half-points
        for tag in ("w:sz", "w:szCs"):
            sz = OxmlElement(tag)
            sz.set(qn("w:val"), "21")
            rPr.append(sz)

        if color_hex:
            c = OxmlElement("w:color")
            c.set(qn("w:val"), color_hex)
            rPr.append(c)

        r.append(rPr)
        t = OxmlElement("w:t")
        t.set(qn("xml:space"), "preserve")
        t.text = content
        r.append(t)
        return r

    new_p.append(make_run(label, bold=True, color_hex="1F4E79"))
    new_p.append(make_run(text, bold=False, color_hex="222222"))
    p_elem.addnext(new_p)
    return new_p


def split_and_insert(p_elem, split_at_img_index: int, label: str, text: str):
    """拆分同段并排的 [代码图, 结果图]，将解析插在两张图之间"""
    img_runs = [
        child for child in list(p_elem)
        if child.tag == qn("w:r") and child.findall(".//" + qn("a:blip"))
    ]
    assert len(img_runs) >= 2, f"Expected >=2 image runs, got {len(img_runs)}"

    children = list(p_elem)
    idx = children.index(img_runs[split_at_img_index])
    trailing = children[idx:]

    # 插入解析段落
    analysis_p = insert_paragraph_after(p_elem, label, text)

    # 新建段落承接结果图
    res_p = OxmlElement("w:p")
    pPr = p_elem.find(qn("w:pPr"))
    if pPr is not None:
        res_p.append(copy.deepcopy(pPr))
    for elem in trailing:
        p_elem.remove(elem)
        res_p.append(elem)
    analysis_p.addnext(res_p)


# 2. 配置需要插入的解析映射：{段落索引: (模式, 标签, 解析正文)}
#    模式 'after'：在当前段落后直接插入
#    模式 'split'：将当前段落的第 2 张图拆到解析段落之后
EDITS = {
    21: ("after", "代码解析：", "使用 SELECT * 配合 FROM t_book 查询图书信息表中的全部字段与记录。"),
    44: ("split", "代码解析：", "通过三表连接与 DISTINCT 去重查询借书学生的姓名和所在院系。"),
    # ... 按实际探测结果继续补充
}

# 3. 倒序执行修改，防止索引偏移
paras = list(cell.paragraphs)
for idx in sorted(EDITS.keys(), reverse=True):
    mode, label, text = EDITS[idx]
    p_elem = paras[idx]._element
    if mode == "after":
        insert_paragraph_after(p_elem, label, text)
    elif mode == "split":
        split_and_insert(p_elem, 1, label, text)

doc.save(SRC)

# 4. 自动完整性校验
doc_check = docx.Document(SRC)
cell_check = doc_check.tables[1].rows[3].cells[0]
new_img_count = sum(
    len(p._element.findall(".//" + qn("a:blip")))
    for p in cell_check.paragraphs
)
analysis_count = sum(1 for p in cell_check.paragraphs if p.text.startswith("代码解析："))

print(f"写入完成！段落数: {len(paras)} -> {len(cell_check.paragraphs)}")
print(f"图片数校验: {orig_img_count} -> {new_img_count}")
print(f"已插入解析数: {analysis_count}")
assert new_img_count == orig_img_count, "图片数量不一致，请从备份恢复！"
assert analysis_count == len(EDITS), "插入数量与配置不符！"
```

---

## 5. 常见问题与排查

| 问题现象 | 原因分析 | 解决方法 |
| :--- | :--- | :--- |
| `PermissionError: [Errno 13]` | 目标 `.docx` 文件正在被 Word 或 WPS 打开锁定 | 关闭 Word/WPS 后重新运行脚本 |
| 探测时查不到图片（`blip=0`） | 文档由旧版 `.doc` 转换而来，图片使用的是 VML 格式（`v:imagedata`） | 先在 Word 中“另存为”新版 `.docx`，或在查找逻辑中兼容 VML 节点 |
| 中文显示为默认等线而非宋体 | 仅设置了 `w:ascii` 字体，未设置东亚字体 | 确保在 `w:rFonts` 中设置了 `w:eastAsia="宋体"` |
| 代码解析出现在结果图下方 | 代码图与结果图在同一个 `<w:p>` 段落里 | 将该段落的 `EDITS` 模式从 `'after'` 改为 `'split'` |
| 同一行有多张代码图（无结果图） | 如多条 `UPDATE` 语句并排展示 | 使用 `'after'` 模式，将两条语句的解析合并写在下方即可 |
