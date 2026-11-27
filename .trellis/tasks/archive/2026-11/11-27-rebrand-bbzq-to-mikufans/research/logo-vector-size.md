# Logo 矢量化与体积试验

## 当前资源

- 当时 README 使用的 `assets/mikufans-logo.png` 为 848×654、469,135 字节；用户确认的构图原图为 1536×1024、1,424,820 字节。两者已按用户要求清理；当前 README 使用根目录中的精修 SVG。
- 原 BBZQ 启动图标 `app/src/main/res/mipmap-anydpi/ic_launcher.xml` 为 Android VectorDrawable，共 6 个 path、1,155 字节。`AndroidManifest.xml` 的普通和圆形图标均引用它。图案复杂度与新 Logo 不同，不能据此推算新 Logo 的体积。
- `app/build.gradle.kts` 的最低版本是 API 26；本次同步修正了 `design.md` 中过时的 API 24 表述。

## 试验条件

2026-11-27 使用 README PNG 为输入，在 `/tmp` 中生成对照文件，没有修改项目图标。先用 Pillow 的 Lanczos 缩放、FastOctree 减色，再逐色调用本机 Potrace 1.16 对像素区域描摹为 SVG 路径；该方法会损失细节，结果不是人工精修或高质量描摹的上限。下面的 PNG / WebP 无损是相对于缩放后的像素数据，不代表可无损还原 848×654 原图。WebP 有损使用质量参数 90。

| 资源 | 尺寸或条件 | 文件大小 |
| --- | --- | ---: |
| 当前 PNG | 848×654 | 469,135 B（约 458 KiB） |
| 缩小的 PNG | 432×333 | 149,743 B（约 146 KiB） |
| 无损 WebP | 432×333 | 104,924 B（约 102 KiB） |
| 有损 WebP | 432×333、质量 90 | 38,386 B（约 37.5 KiB） |
| PNG | 192×148 | 38,756 B（约 37.8 KiB） |
| 无损 WebP | 192×148 | 28,054 B（约 27.4 KiB） |
| 有损 WebP | 192×148、质量 90 | 12,776 B（约 12.5 KiB） |
| SVG 描摹样品 | 432×333，减色至最多 32 色，方形画布 | 142,356 B（约 139 KiB） |
| VectorDrawable 描摹样品 | 同一组路径，方形画布 | 142,877 B（约 140 KiB） |
| SVG 描摹样品 | 432×333，减色至最多 64 色 | 337,103 B（约 329 KiB） |
| SVG 描摹样品 | 848×654，减色至最多 64 色 | 844,761 B（约 825 KiB） |

32 色样品包含 27 个非透明颜色层、689 个轮廓。白色背景对照可见轮廓边缘、半透明区域与颜色细节出现斑点或缝隙，不能直接作为最终 Logo。增大颜色数量并不保证该简易算法恢复原图：轮廓数量和文件体积也会增长。

## Android 资源打包试验

用本地 Android SDK `aapt2` 37.0.0、API 26 最低版本和临时最小 manifest 分别编译、链接样品；以下数字是单个资源条目在临时 APK 中的压缩后大小，并非完整应用 APK 增量，也不代表多密度适配的总成本：

- 32 色 VectorDrawable：50,831 B；二进制 XML 含 27 个 path，未发现 `STRING_TOO_LARGE` 标记。
- 432×333 PNG：149,743 B；无损 WebP：104,924 B；质量 90 的有损 WebP：38,386 B。
- 192×148 PNG：38,756 B；无损 WebP：28,054 B；质量 90 的有损 WebP：12,776 B。
- 原 BBZQ VectorDrawable：653 B。

64 色 XML 的部分 `pathData` 太长：本次 `aapt2 link` 报告 `string too large` 并将数据替换为 `STRING_TOO_LARGE`，即使命令生成了 APK，也不能把它当作有效图标。可通过拆分路径或改变描摹方法研究解决，但尚未验证。

## 判断与待验证项

新 Logo 可以描摹为真实 SVG，再转换为 Android VectorDrawable。一次简易试验说明矢量并非天然比同分辨率位图小：32 色样品压缩后的资源大于质量 90 的 WebP，也大于 192 像素位图；不同参数、绘制方式、尺寸和多个密度资源会改变结果。用户随后选择精修矢量版，结果与尚待核实的限制见下文。

## 精修矢量候选

2026-11-27 以 `assets/mikufans-logo.png` 为输入，清理透明边缘后，使用 [VTracer 1.0.0-alpha.4](https://github.com/visioncortex/vtracer/releases/tag/1.0.0-alpha.4) 的彩色 cutout 分层、贝塞尔曲线和简化选项重新描摹，随后为色块边缘增加同色细描边，并手动补回两侧腮红。二进制下载的 SHA-256 与官方 release 的 `2058f611b48ed49497f78883bde47435531e9e17e3a79428432d1528bdb12e2a` 一致。

- [精修 SVG](../../../../../../mikufans-logo.svg)：55,680 B（约 54.4 KiB），127 个 path，无内嵌位图。画布为 848×654；用户已确认该视觉效果。
- [Android VectorDrawable 候选](mikufans-logo-refined.xml)：63,728 B（约 62.2 KiB），同样 127 个 path；848×848 视口中对原构图垂直居中，单个 pathData 最大约 11.5 kB。
- [原图与 SVG 的浅色／深色背景对比](mikufans-logo-refined-comparison.webp)；[48–192 像素预览](mikufans-logo-refined-sizes.png)；[Android 11 实机矢量与原图对比](mikufans-logo-android11-comparison.png)。

SVG 经 XML 解析确认仅包含路径和根元素；对应 Android XML 使用 `aapt2` 37.0.0 编译及链接后，二进制资源保留 127 个 path、无 `STRING_TOO_LARGE` 标记；临时 APK 中该条目压缩后 24,046 B（约 23.5 KiB）。这是独立测试包的资源条目大小，不是完整应用 APK 的实测增量。

在 Android 11 / API 30 的 `rk3568_firefly_aioj` 开发板，通过仅含预览资源的临时应用，以 240dp 显示 VectorDrawable 和相同构图的 PNG；截图为实机输出，预览包已移除。按方形画布离线模拟完整圆形蒙版时，没有主体像素落到圆外；这不能代替实际桌面、其他形状蒙版或模块管理器测试。

精修版保留了人物、字标与透明外部区域，抑制了初次描摹的明显白缝；它仍是对位图的近似，原来的柔和过渡被简化，部分细节并非逐像素一致。用户随后确认视觉效果并要求开始实施；48 像素预览中的字标较小，桌面实际显示和实施验证另见任务验证记录。
