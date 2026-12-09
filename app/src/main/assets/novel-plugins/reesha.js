const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://syrdroid.com";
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
  if (!response.ok) throw new Error(`تعذر تحميل ريشة: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function isNovelUrl(url) {
  const parts = absolute(url).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return parts[0] === "s" && parts.length === 2;
}
function novelsFrom($, selector) {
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
  id: "reesha",
  name: "ريشة",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const route = options && options.showLatestNovels ? "/novels?sort=updated" : "/novels";
    const $ = await loadPage(`${BASE}${route}${route.includes("?") ? "&" : "?"}page=${p}`);
    return novelsFrom($, 'a[href^="/s/"],a[href*="syrdroid.com/s/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/novels?q=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href^="/s/"],a[href*="syrdroid.com/s/"]');
        if (items.length) return items;
        lastError = new Error("لم تعثر ريشة على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في ريشة.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovelUrl(url)) throw new Error("رابط رواية ريشة غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim();
    if (!name) throw new Error("لم أجد صفحة الرواية في ريشة.");
    const chapters = [], seen = new Set();
    $("a[href^='/read/'],a[href*='syrdroid.com/read/']").each((_, el) => {
      const a = $(el), href = absolute(a.attr("href")), label = a.text().trim() || a.attr("title") || "";
      const parts = href.replace(BASE, "").split("/").filter(Boolean);
      if (parts.length !== 3 || parts[0] !== "read" || seen.has(href) || !/^\d+$/.test(parts[2])) return;
      seen.add(href);
      chapters.push({ name: label || `الفصل ${parts[2]}`, path: href, chapterNumber: number(label) ?? Number(parts[2]) });
    });
    const image = $('meta[property="og:image"]').attr("content") || $("main img").first().attr("src");
    const text = $("main").text();
    const author = $("a[href*='/u/'],a[href*='/authors/']").first().text().trim();
    return {
      path: url, name, cover: absolute(image) || null,
      summary: $(".summary,.synopsis").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: author || null,
      genres: $("a[href*='/c/'],a[href*='/categories/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ") || null,
      chapters, totalPages: 1,
      status: /مكتمل|مكتملة/.test(text) ? "مكتمل" : /مستمرة|مستمر/.test(text) ? "مستمر" : null,
    };
  },

  async parseChapter(path) {
    const url = absolute(path);
    if (!/^https:\/\/syrdroid\.com\/read\/[A-Za-z0-9_-]+\/\d+/.test(url)) throw new Error("رابط فصل ريشة غير صالح.");
    const $ = await loadPage(url);
    const text = $("main").text();
    if (/القراءة الكاملة داخل تطبيق ريشة فقط|أكمل القراءة في تطبيق ريشة/i.test(text) && text.length < 800) {
      throw new Error("هذا الفصل متاح داخل تطبيق ريشة الرسمي فقط.");
    }
    const selectors = [".chapter-content", "article", "main"];
    let content = null, best = 0;
    for (const selector of selectors) {
      $(selector).each((_, el) => {
        const node = $(el), len = node.text().trim().length;
        if (len > best && len > 500) { best = len; content = node; }
      });
    }
    if (!content) throw new Error("لم أجد النص العام لهذا الفصل على موقع ريشة.");
    content.find("script,style,nav,header,footer,button,iframe,.comments").remove();
    return content.html();
  },
};

module.exports = plugin;
