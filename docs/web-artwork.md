# 工作台插图

## DevArena 标志

<img src="../dev-arena-web/public/arena.svg" alt="带代码符号的环形竞技场，左下角收成对话气泡" width="96" height="96">

从向店主提问，到写代码、跑验收，DevArena 的练习始于一次对话。标志把对话气泡的尖角接在环形竞技场下方，场馆正面的 `</>` 代表开发者。

浏览器标签页、侧栏、手机导航和场景标题共用[图标源文件](../dev-arena-web/public/arena.svg)。[DevArena 字标](../dev-arena-web/src/components/ArenaWordmark.vue)用矢量路径绘制，`v` 和 `A` 之间的两条斜线呼应图标中的斜杠。字标随主题切换颜色，不依赖本机字体。

## 场景大厅

场景大厅、场景详情和项目缩略图共用[自习室](../dev-arena-web/public/scenarios/study-room-ink.webp)和[茶饮店](../dev-arena-web/public/scenarios/tea-shop-ink.webp)的手绘风格封面。两张图都使用内置 imagegen 生成，用 sharp 转为 1430 × 550 的 WebP，随前端一起加载。标题、标签和收藏按钮由页面渲染。

[返回工作台说明](../dev-arena-web/README.md) · [查看当前大厅](images/scenario-library.png)

<details>
<summary>查看两张封面的生成提示词</summary>

两次生成都使用以下开头，再分别追加对应的场景描述。

```text
Use case: illustration-story
Asset type: A single print-quality panoramic full-bleed 2.6:1 horizontal editorial illustration for a Chinese coding practice library. Output just the artwork, no mockup, no text, no frame.
Style: Sophisticated and charming hand-drawn illustration for the kind of literary magazine that would be read by a developer. Sparse confident loose dark warm charcoal pen contour lines of varying weight, economical gestures and only some lively hatch marks, matte flat opaque shapes of two spot inks with subtle dry grain imperfectly registered against the linework. A whimsical, sunny, modern, elegantly restrained screen print. Cream paper shows through at least half the drawing, light and breathable, a few dense dark shapes. The picture should be clear, very legible and iconic at only 440 x 164. Objects and architecture naturally run off the sides. Leave near top right a small quiet area for a button to be applied later. Place all defining features in the center 65% vertically so it reads when cropped to an even wider image. No people, no writing or lettering or digits at all, no logo, no border, no margins, no grids, no pixel art, no 3D, no photo, no gradients, no sepia overall tint, no realistic rendering, no neon, no excessive detail. Very wide landscape view.
```

### 自习室预约系统

```text
Subject: A quiet, very inviting sunlit study room by a broad window overlooking a few simple distant rooftops, a large foreground wooden shared study table receding to the right framed by the backs of two simple spindle chairs. A memorable bright burnt-orange articulated architect desk lamp bends over a single open book with pen on the table just LEFT of center. Some casually stacked books on the left, small bookshelves at far left, tall leafy potted plant right. Long sharp angular late-afternoon sun shadows and window mullions. A few minimal stylized wispy clouds and a couple of ink birds beyond the glass.
Palette: warm pale apricot-ivory paper, dark espresso ink, solid persimmon orange on lamp and tiny book details, light muted peach blocks on table shadows, walls and sky. Monochrome charcoal foliage. Mood of warmth, calm and concentration.
```

### 茶饮店自提点单系统

```text
Subject: A delightful sunny front view of a small Taiwanese bubble milk tea street kiosk with an inviting wide scalloped striped canvas awning across the upper half of the view, distinctive muted sage-green and ivory vertical stripes. The counter window facing us, neatly spaced small glass tea canisters on a shelf, a little stack of blank paper cups. A prominent round hanging ivory pictogram sign, just left of center at the corner of the shop, bears only a bold black outlined cup of bubble tea with black tapioca pearls and a straw. Two takeaway cups of milk tea with straws and black pearls stand together on the counter below. A few large potted leaves on the right and tree branches overhead at left. Dappled strong afternoon sunlight, simplified shapes, close enough that the shop window fills the frame.
Palette: light warm ivory paper, dark warm charcoal ink, solid dull eucalyptus green accents on stripes, joinery and foliage, lighter pale silvery sage green on wall, tiny warm orange-brown details on milk tea cups. A relaxed, friendly neighborhood feel.
```

</details>

## 早期像素风插图

V1.1.0 的三张插图使用内置 imagegen 生成，再用 sharp 转成 WebP，和应用一起提供。浏览器加载图片时无需访问外部图片服务。标题、难度、简介和按钮都由页面渲染，图片本身不含训练规则。

[查看 V1.1.0 大厅](images/workspace-v1.1.0.png)

### 工作台横幅

[arena.webp](../dev-arena-web/public/arena.webp)

<details>
<summary>查看生成提示词</summary>

```text
Use case: illustration-story. Website header art ONLY, a very wide panoramic 3:1 pixel art illustration, no words. A single very cute tiny flying developer robot, body in three-quarter view facing left, white square chunky helmet with one short antenna ending in a small golden yellow ball, purple headphone ears, very dark navy visor with two cheerful turquoise pixel eyes, white body, purple gloves, small purple feet trailing behind. The robot hovers and holds an open silver-lavender laptop while flying left, a small purple pixel code glyph </> centered on the back of the laptop, two short pale cyan jet trails float behind. A few independent 4-point gold and white pixel sparkles. Clearly readable silhouette at small size. Robot and laptop grouped in the right area centered at 68% of the image width and 50% height, fully visible and spanning at most 65% of picture height, with open sky margins above and below. The far background is very soft light pastel lilac blue sky, a few blocky fluffy white pixel clouds and a low distant monochrome lavender city skyline at the bottom edge. Background is MUCH paler and less detailed than the mascot. Left third is near-empty clean very pale blue-lavender sky. Cheerful, clean cute premium 16-bit pixel art with true chunky square pixel edges and carefully stepped shading, compact legible colored planes. Palette of cool white, cornflower, periwinkle, indigo and lavender. No text or typographic overlay, no human, no watermark, no borders, no web UI elements, no photo. Landscape ultra wide 3:1.
```

</details>

### 自习室预约系统

[scenarios/study-room.webp](../dev-arena-web/public/scenarios/study-room.webp)

<details>
<summary>查看生成提示词</summary>

```text
Use case: illustration-story. Asset type: a single original horizontal panoramic card cover for a software training app, aspect ratio 2.4:1. Draw an inviting independent city study room at golden hour, in remarkably beautiful premium hand-placed pixel art. Pure image, full-bleed, no interface. Scene is seen from the perspective of a seated student at a desk, slightly to one side, across a long warm honey oak reading table with several blue-cushion wooden chairs, books, an open notebook, pen and two elegant dark navy articulated study lamps. A larger iconic desk lamp and books are at the left third. Big wall of tall steel-blue framed picture windows across the middle and right reveals a luminous periwinkle blue city skyline with towers, fluffy peach-pink evening cumulus and a few sparkling windows. A bookshelf in the far left, climbing vines and vibrant blue-green potted plants frame the outer edges. Sunlight strikes the desk in warm diagonal strips. Clear airy sky, bright and clean, cozy independent reading lounge, not a computer lab. Balanced iconic medium scale objects easily readable even at 480px wide. Use true 16-bit pixel clusters, stepped edges and shadows on a consistent grid, hints of careful dithering, crisp charming deep indigo edges, tasteful nuanced periwinkle, cobalt, cornflower blue, and lavender palette with apricot lights and yellow highlights. Cinematic layered depth like an award-winning cozy pixel adventure background. Level camera with slight perspective diagonal, crop-safe center 75% height contains focal objects. No people, no words, letters, branding, logos, captions, watermarks, not a photo, no soft painting or blur. No frame or border. Wide landscape, 2.4:1.
```

</details>

### 茶饮店自提点单系统

[scenarios/tea-shop.webp](../dev-arena-web/public/scenarios/tea-shop.webp)

<details>
<summary>查看生成提示词</summary>

```text
Use case: illustration-story. Asset type: one original panoramic horizontal cover, 2.4:1 ratio. Create a beautiful, joyful pixel art street scene of a contemporary East Asian bubble milk tea store's takeaway window in sunny late afternoon. Sidewalk view across a honey wood serving counter. Wide mint-and-cream striped scalloped awning, lush ivy, teal painted metal window frames. Iconic round cream hanging sign on the left showing a SINGLE pixel pictogram of a boba cup and straw, no writing. Two hero drinks with black tapioca pearls and straws, one peach milk tea and one matcha, standing together clearly visible on the sunlit counter slightly right of center. An open shop window behind with neat rows of small cups in shelves, drinks equipment, warm pendant lamps, and small menu panels showing only tiny color blocks and tiny drink pictograms. A sunlit tree-lined street and distant buildings recede to the right edge. Frame the edges with bright emerald leaves and peach flower clusters, light and shadow patterns. Inviting tranquil summer scene. True 16-bit pixel art with clear pixel clusters and jagged stepped detail, consistent grid, rich colors, deep indigo outline accents, evocative as a premium cozy city pixel adventure background. Deliberate fresh palette of pale aqua, jade green, warm ivory, caramel oak, coral orange and golden lemon sunlight. Rich but uncluttered, instantly legible at 480px wide, balanced iconic shapes, slightly angled cinematic composition. Full bleed, center 75% height shows sign, drinks and details. No people, no words, no letters, no actual branding, no captions, watermarks, no frame, no soft painting, no blur. Wide landscape aspect ratio 2.4:1.
```

</details>
