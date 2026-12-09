const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://saraab.io";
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
  if (!response.ok) throw new Error(`تعذر تحميل سراب: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function isNovelUrl(url) {
  const parts = absolute(url).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return parts[0] === "fiction" && parts.length === 3;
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
  id: "saraab",
  name: "سراب",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const route = options && options.showLatestNovels ? "/fiction?sort=updated" : "/";
    const $ = await loadPage(`${BASE}${route}${route.includes("?") ? "&" : "?"}page=${p}`);
    return novelsFrom($, 'a[href*="/fiction/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/fiction?search=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/?q=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href*="/fiction/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر سراب على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في سراب.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovelUrl(url)) throw new Error("رابط رواية سراب غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim();
    if (!name) throw new Error("لم أجد صفحة الرواية في سراب.");
    const chapters = [], seen = new Set();
    $("a[href*='/chapters/']").each((_, el) => {
      const a = $(el), href = absolute(a.attr("href")), label = a.text().trim() || a.attr("title") || "";
      if (!href.startsWith(url + "/chapters/") || seen.has(href) || !label) return;
      seen.add(href);
      chapters.push({ name: label, path: href, chapterNumber: number(label) });
    });
    const image = $('meta[property="og:image"]').attr("content") || $("main img").first().attr("src");
    const text = $("body").text();
    const tags = $("a[href*='/tag/'],a[href*='/genre/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ");
    return {
      path: url, name, cover: absolute(image) || null,
      summary: $(".description,.synopsis").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: $("a[href*='/author/']").first().text().trim() || null,
      genres: tags || null,
      status: /مكتمل|مكتملة/.test(text) ? "مكتمل" : /مستمرة|مستمر/.test(text) ? "مستمر" : null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const selectors = ["[data-chapter-content]", ".chapter-content", "#chapter-content", ".prose", "article", "main"];
    let content = null, best = 0;
    for (const selector of selectors) {
      $(selector).each((_, el) => {
        const node = $(el), len = node.text().trim().length;
        if (len > best && len > 250) { best = len; content = node; }
      });
    }
    if (!content) {
      throw new Error("يعرض موقع سراب فهرس الفصل، لكن نص القراءة لم يظهر في صفحة الويب العامة. لم يتم تجاوز أي تسجيل دخول أو قيد وصول.");
    }
    content.find("script,style,nav,header,footer,button,iframe,.comments").remove();
    return content.html();
  },
};

module.exports = plugin;
