const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://asagiri.vip";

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
  if (!response.ok) throw new Error(`تعذر تحميل ASAGIRI: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function isNovel(path) {
  const parts = absolute(path).replace(/^https?:\/\/[^/]+/i, "").split(/[?#]/)[0].split("/").filter(Boolean);
  return parts.length === 2 && parts[0] === "novels";
}
function extractNovels($, selector) {
  const items = [], seen = new Set();
  $(selector).each((_, el) => {
    const a = $(el).is("a") ? $(el) : $(el).find("a[href]").first();
    const href = absolute(a.attr("href"));
    if (!a.length || !isNovel(href) || seen.has(href)) return;
    const name = a.find("h1,h2,h3,h4,.title").first().text().trim() || a.attr("title") || a.text().trim();
    if (!name) return;
    const img = a.find("img").first();
    seen.add(href);
    items.push({ name, path: href, cover: absolute(img.attr("src") || img.attr("data-src")) || null });
  });
  return items;
}
function collectChapters($, chapters, seen) {
  $("a[href*='/chapters/']").each((_, el) => {
    const a = $(el), href = absolute(a.attr("href"));
    const label = a.text().trim() || a.attr("title") || "";
    if (!href.startsWith(BASE) || seen.has(href) || !label) return;
    seen.add(href);
    chapters.push({ name: label, path: href, chapterNumber: number(label) });
  });
}

const plugin = {
  id: "asagiri",
  name: "ASAGIRI",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const url = options && options.showLatestNovels
      ? `${BASE}/novels?sort=updated&page=${p}`
      : `${BASE}/novels?page=${p}`;
    const $ = await loadPage(url);
    return extractNovels($, 'a[href^="/novels/"],a[href*="asagiri.vip/novels/"]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/search?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/novels?search=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/novels?q=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = extractNovels($, 'a[href^="/novels/"],a[href*="asagiri.vip/novels/"]');
        if (items.length) return items;
        lastError = new Error("لم يعثر ASAGIRI على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في ASAGIRI.");
  },

  async parseNovel(path) {
    const url = absolute(path).split(/[?#]/)[0].replace(/\/$/, "");
    if (!isNovel(url)) throw new Error("رابط رواية ASAGIRI غير صالح.");
    const $ = await loadPage(url);
    const name = $("h1").first().text().trim() || $('meta[property="og:title"]').attr("content");
    if (!name) throw new Error("لم أجد صفحة الرواية في ASAGIRI.");
    const img = $('meta[property="og:image"]').attr("content") || $("main img").first().attr("src");
    const chapters = [], seen = new Set();
    collectChapters($, chapters, seen);
    const statusText = $("main").text();
    const genres = $("a[href*='/categories/'],a[href*='/tags/']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ");
    const bodyText = digits($("body").text());
    const totalMatch = bodyText.match(/الصفحة\s*\d+\s*من\s*(\d+)/);
    const totalPages = Math.max(1, Math.min(500, Number(totalMatch && totalMatch[1]) || 1));
    // ASAGIRI exposes the chapter index in fixed-size pages at /novels/{id}/pages/{page}.
    // Fetch in small batches so long series do not create a burst of hundreds of requests.
    for (let start = 2; start <= totalPages; start += 8) {
      const pages = [];
      for (let page = start; page < Math.min(totalPages + 1, start + 8); page++) pages.push(page);
      const pageResults = await Promise.all(pages.map(async page => ({ page, $: await loadPage(`${url}/pages/${page}`) })));
      pageResults.sort((a, b) => a.page - b.page).forEach(result => collectChapters(result.$, chapters, seen));
    }
    return {
      path: url, name, cover: absolute(img) || null,
      summary: $(".prose,.synopsis,.description,[class*='description']").first().text().trim() || $('meta[name="description"]').attr("content") || null,
      author: $("a[href*='/authors/']").first().text().trim() || null,
      genres: genres || null,
      status: /مكتمل|مكتملة|complete/i.test(statusText) ? "مكتمل" : /مستمر|ongoing/i.test(statusText) ? "مستمر" : null,
      chapters, totalPages,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const selectors = [".chapter-content", "#chapter-content", ".prose", "article", "main"];
    let content;
    for (const selector of selectors) {
      const node = $(selector).first();
      if (node.length && node.text().trim().length > 120) { content = node; break; }
    }
    if (!content) throw new Error("لم أجد نص الفصل في صفحة ASAGIRI.");
    content.find("script,style,nav,header,footer,button,iframe,.comments").remove();
    return content.html();
  },
};

module.exports = plugin;
