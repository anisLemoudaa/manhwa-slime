const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://novelness.net";
function absolute(value) {
  const url = String(value || "").trim();
  if (!url) return "";
  if (/^https?:\/\//i.test(url)) return url;
  if (url.startsWith("//")) return "https:" + url;
  return BASE + (url.startsWith("/") ? url : "/" + url);
}
function digits(value) {
  return String(value || "").replace(/[٠-٩]/g, d => String("٠١٢٣٤٥٦٧٨٩".indexOf(d))).replace(/[۰-۹]/g, d => String("۰۱۲۳۴۵۶۷۸۹".indexOf(d)));
}
function number(value) {
  const text = digits(value);
  const match = text.match(/(?:الفصل|فصل|chapter)\s*[:：#-]?\s*(\d+(?:\.\d+)?)/i) || text.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}
async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) throw new Error(`تعذر تحميل Novelness: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function isNovelUrl(url) {
  const parts = absolute(url).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return parts[0] === "novels" && parts.length === 2;
}
function novelList($, selector) {
  const items = [], seen = new Set();
  $(selector).each((_, el) => {
    const a = $(el).is("a") ? $(el) : $(el).find("a[href]").first();
    if (!a.length) return;
    const href = absolute(a.attr("href"));
    if (!isNovelUrl(href) || seen.has(href)) return;
    const name = a.find("h1,h2,h3,h4,.title").first().text().trim() || a.attr("title") || a.text().trim();
    if (!name) return;
    const img = a.find("img").first();
    seen.add(href);
    items.push({ name, path: href, cover: absolute(img.attr("src") || img.attr("data-src")) || null });
  });
  return items;
}

const plugin = {
  id: "novelness",
  name: "Novelness",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const route = options && options.showLatestNovels ? "/novels?sort=updated" : "/novels";
    const $ = await loadPage(`${BASE}${route}${route.includes("?") ? "&" : "?"}page=${p}`);
    return novelList($, 'a[href*="/novels/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/novels?search=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/novels?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/?s=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelList($, 'a[href*="/novels/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر Novelness على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في Novelness.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovelUrl(url)) throw new Error("رابط رواية Novelness غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim() || $('meta[property="og:title"]').attr("content");
    if (!name) throw new Error("لم أجد صفحة الرواية في Novelness.");
    const chapters = [], seen = new Set();
    $("a[href]").each((_, el) => {
      const a = $(el), href = absolute(a.attr("href")), label = a.text().trim() || a.attr("title") || "";
      if (!href.startsWith(BASE) || href === url || seen.has(href)) return;
      const pathPart = href.replace(BASE, "").split(/[?#]/)[0];
      if (!/(chapter|chapters|read|episode|الفصل)/i.test(pathPart + " " + label)) return;
      if (!label || pathPart.split("/").filter(Boolean).length < 3) return;
      seen.add(href);
      chapters.push({ name: label, path: href, chapterNumber: number(label) });
    });
    const image = $('meta[property="og:image"]').attr("content") || $("main img").first().attr("src");
    const text = $("main").text();
    const genres = $("a[href*='/categories/'],a[href*='/genres/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ");
    return {
      path: url, name, cover: absolute(image) || null,
      summary: $(".prose,.description,.synopsis,[class*='description']").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: $("a[href*='/authors/']").first().text().trim() || null,
      genres: genres || null,
      status: /مكتمل|مكتملة|completed/i.test(text) ? "مكتمل" : /مستمر|مستمرة|ongoing/i.test(text) ? "مستمر" : null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const selectors = [".chapter-content", "#chapter-content", ".prose", ".reader-content", "article", "main"];
    let content = null, best = 0;
    for (const selector of selectors) {
      $(selector).each((_, el) => {
        const node = $(el), len = node.text().trim().length;
        if (len > best && len > 180) { best = len; content = node; }
      });
    }
    if (!content) throw new Error("تعذر الوصول إلى نص الفصل العام في Novelness؛ قد تكون بنية صفحة القراءة قد تغيرت.");
    content.find("script,style,nav,header,footer,button,iframe,.comments").remove();
    return content.html();
  },
};

module.exports = plugin;
