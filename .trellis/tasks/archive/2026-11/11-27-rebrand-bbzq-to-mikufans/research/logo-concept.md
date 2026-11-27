# Logo 概念图记录

## 状态

- 用户选择青绿色、简洁 `m` 的方向，并指定以初音未来和 `mikufans` 组成 Logo。
- 原候选图将字标置于人物下方；第二张按用户要求将字标上移到初音形象前方，用户已回复“不错；就这样”确认采用该画面。两者均由内置 imagegen 生成，原始大图已按用户要求清理；用户随后确认了[精修矢量版](../../../../../../mikufans-logo.svg)。
- 两张图片均为 1536×1024 RGBA PNG；已检查四角 alpha 为 0，画面包含半透明效果。桌面小图标、系统蒙版和不同背景的实际效果尚未验证。
- 第一版字标对比不足，因此保留角色主体、只针对字标清晰度再生成一版；两个原候选图文字均可辨认为小写 `mikufans`。

## 图像生成提示词

首次生成使用内置 imagegen，指定透明背景，提示词为：

> Use case: logo-brand. Create one polished logo concept for an Android app called mikufans. Subject: the recognizable character Hatsune Miku, with turquoise twin-tails, drawn as a friendly simplified anime mascot; integrate a clean lowercase m silhouette into the hair or mark. Pair the character mark with a clear custom lowercase wordmark reading exactly 'mikufans' (m-i-k-u-f-a-n-s). Style: clean, contemporary, crisp vector-like illustration with a restrained turquoise/teal palette and strong readability, not a complex full-scene illustration. Composition: one centered, compact brand lockup with generous clear space; the mascot mark should also be recognizable by itself at small launcher-icon sizes. Transparent background. Do not add other text, watermarks, mockups, multiple variants, or extraneous objects.

第二次以第一版为输入，指定透明背景，提示词为：

> Edit this existing logo concept. Preserve the Hatsune Miku mascot, her wink, turquoise twin-tails forming the lowercase m, headset, face, pose, composition and colors as closely as possible. Change the wordmark only: make every letter equally clear and high-contrast, spelling exactly 'mikufans' in lowercase (m-i-k-u-f-a-n-s), using a crisp white or light-aqua fill with a solid dark-teal outline so it remains legible on light and dark backgrounds. Remove the dark glow obscuring the text, avoid clipping, and leave comfortable clear space below it. Keep the background truly transparent. No additional text or objects.

第三次以字标置于人物下方的原候选图为输入，指定透明背景，提示词为：

> Edit this existing logo composition. Use the existing Hatsune Miku artwork itself as the large background subject, keeping the same smiling, winking face, headphones, turquoise twin-tails, m-shaped hair, colors and illustration style. Move the existing 'mikufans' wordmark upward from its separate row underneath and place it in the foreground, visibly overlaying the lower part of the Miku illustration and hair. Keep the wordmark centered, prominent, clearly in front of the character, and spelled exactly 'mikufans' in lowercase. Preserve the same readable white lettering and dark teal outline. Keep Miku's eyes and facial expression visible. Do not add any other text or objects. Preserve the transparent outer background.

## 后续判断

- 用户已确认字标前置版角色风格和构图；后续适配以该图为基准，不擅自删除字标或更改人物构图。
- 完整 Logo 的字标与角色组合需要在 Android 桌面小图标中验证小尺寸识别、留白、透明边缘、不同背景及系统裁切；若存在冲突，记录证据后再确认取舍。
- 记录生成来源；涉及初音未来形象的实际发布用途和素材使用条件应在发布前核查，不能把角色本身误记为项目原创。
