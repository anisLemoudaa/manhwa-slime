const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://favnol.com";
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
  const match = text.match(/(?:الفصل|فصل|chapter|البارت|بارت)\s*[:：#-]?\s*(\d+(?:\.\d+)?)/i) || text.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}
async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) throw new Error(`تعذر تحميل FAVNOL: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function isNovelUrl(url) {
  const parts = absolute(url).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return parts.length === 2 && parts[0] === "novels";
}
function novelsFrom($, selector) {
  const items = [], seen = new Set();
  $(selector).each((_, el) => {
    const a = $(el).is("a") ? $(el) : $(el).find("a[href]").first();
    if (!a.length) return;
    const href = absolute(a.attr("href"));
    if (!isNovelUrl(href) || seen.has(href)) return;
    const name = a.find("h1,h2,h3,h4,.title,.novel-title").first().text().trim() || a.attr("title") || a.text().trim();
    if (!name) return;
    const img = a.find("img").first();
    seen.add(href);
    items.push({ name, path: href, cover: absolute(img.attr("data-src") || img.attr("src")) || null });
  });
  return items;
}

const plugin = {
  id: "favnol",
  name: "FAVNOL",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const url = options && options.showLatestNovels ? `${BASE}/latest?page=${p}` : `${BASE}/?page=${p}`;
    const $ = await loadPage(url);
    return novelsFrom($, 'a[href^="/novels/"],a[href*="favnol.com/novels/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/?q=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href^="/novels/"],a[href*="favnol.com/novels/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر FAVNOL على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في FAVNOL.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovelUrl(url)) throw new Error("رابط رواية FAVNOL غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim() || $('meta[property="og:title"]').attr("content");
    if (!name) throw new Error("لم أجد صفحة الرواية في FAVNOL.");
    const chapters = [], seen = new Set();
    $("a[href]").each((_, el) => {
      const a = $(el), href = absolute(a.attr("href")), label = a.text().trim() || a.attr("title") || "";
      if (!href.startsWith(url + "/") || seen.has(href) || !label) return;
      const suffix = href.slice(url.length + 1).split(/[?#/]/)[0];
      if (!/^\d+$/.test(suffix) && !/(الفصل|فصل|بارت|chapter)/i.test(label)) return;
      seen.add(href);
      chapters.push({ name: label, path: href, chapterNumber: number(label) ?? (Number(suffix) || undefined) });
    });
    const image = $('meta[property="og:image"]').attr("content") || $("main img,article img").first().attr("src");
    const genres = $("a[href*='/categories/'],a[href*='/category/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ");
    const detailsText = $("main").text();
    return {
      path: url, name, cover: absolute(image) || null,
      summary: $(".synopsis,.description,.novel-description").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: $("a[href*='/author/'],.author").first().text().trim() || null,
      genres: genres || null,
      status: /مكتمل|مكتملة|مكتملة|completed/i.test(detailsText) ? "مكتمل" : /مستمرة|مستمر|ongoing/i.test(detailsText) ? "مستمر" : null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const selectors = [".chapter-content", "#chapter-content", ".reading-content", "article .prose", "main article", "article", "main"];
    let content;
    for (const selector of selectors) {
      const node = $(selector).first();
      if (node.length && node.text().trim().length > 250) { content = node; break; }
    }
    if (!content) throw new Error("لم أجد النص العام للفصل في FAVNOL.");
    content.find("script,style,nav,header,footer,iframe,.comments,.chapter-navigation").remove();
    return content.html();
  },
};

module.exports = plugin;
