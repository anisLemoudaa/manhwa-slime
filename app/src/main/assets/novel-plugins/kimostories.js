const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://kimostories.site";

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
function chapterNumber(value) {
  const text = digits(value);
  const match = text.match(/(?:الفصل|فصل|chapter)\s*[:：#-]?\s*(\d+(?:\.\d+)?)/i) || text.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}
async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) throw new Error(`تعذر تحميل كيمو ستوريز: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function cover($, node) {
  const img = $(node).find("img").first();
  return absolute(img.attr("data-src") || img.attr("data-lazy-src") || img.attr("src")) || null;
}
function isNovelUrl(url) {
  const path = absolute(url).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return path.length === 3 && path[0] === "novel" && /^\d+$/.test(path[1]);
}
function novelsFrom($, selector) {
  const result = [], seen = new Set();
  $(selector).each((_, element) => {
    const a = $(element).is("a") ? $(element) : $(element).find("a[href]").first();
    if (!a.length) return;
    const path = absolute(a.attr("href"));
    if (!isNovelUrl(path) || seen.has(path)) return;
    const name = a.find("h1,h2,h3,h4,.title,.novel-title").first().text().trim() || a.attr("title") || a.text().trim();
    if (!name) return;
    seen.add(path);
    result.push({ name, path, cover: cover($, a) });
  });
  return result;
}
function chapterLinks($, novelPath) {
  const result = [], seen = new Set();
  const prefix = novelPath.replace(/\/$/, "");
  $("a[href]").each((_, element) => {
    const a = $(element), href = absolute(a.attr("href"));
    const label = a.text().trim() || a.attr("title") || "";
    if (!href || href === prefix || seen.has(href) || !/(الفصل|فصل|chapter|مقدمة|prologue)/i.test(label)) return;
    if (!href.startsWith(BASE) || href.includes("/login") || href.includes("/novel/") && href.split("/").filter(Boolean).length <= 3) return;
    seen.add(href);
    result.push({ name: label, path: href, chapterNumber: chapterNumber(label) });
  });
  return result;
}

const plugin = {
  id: "kimostories",
  name: "كيمو ستوريز",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const url = options && options.showLatestNovels
      ? `${BASE}/?sort=latest&page=${p}`
      : `${BASE}/?page=${p}`;
    const $ = await loadPage(url);
    return novelsFrom($, 'a[href*="/novel/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/search?keyword=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/?s=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href*="/novel/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر كيمو ستوريز على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في كيمو ستوريز.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovelUrl(url)) throw new Error("رابط رواية كيمو ستوريز غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim() || $('meta[property="og:title"]').attr("content") || $("title").first().text().trim();
    if (!name) throw new Error("لم أجد بيانات الرواية في كيمو ستوريز.");
    const img = $('meta[property="og:image"]').attr("content") || $("main img, article img").first().attr("src");
    const chapters = chapterLinks($, url);
    return {
      path: url, name, cover: absolute(img) || null,
      summary: $(".summary,.description,.novel-description,[class*='synopsis']").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: $("a[href*='/author/'],.author").first().text().trim() || null,
      genres: $("a[href*='/tag/'],a[href*='/genre/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ") || null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const candidates = [".chapter-content", "#chapter-content", ".reading-content", ".read-content", "article", "main"];
    let content;
    for (const selector of candidates) {
      const node = $(selector).first();
      if (node.length && node.text().trim().length > 250) { content = node; break; }
    }
    if (!content) throw new Error("لم يعرض كيمو ستوريز نص الفصل في الصفحة العامة أو أن بنية القراءة تغيرت.");
    content.find("script,style,nav,header,footer,.comments,.chapter-navigation,iframe").remove();
    return content.html();
  },
};

module.exports = plugin;
