const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://novlar.com";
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
  if (!response.ok) throw new Error(`تعذر تحميل نوفلار: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function queryId(url, key) {
  const match = String(url || "").match(new RegExp("[?&]" + key + "=(\\d+)"));
  return match ? match[1] : "";
}
function novelsFrom($, selector) {
  const result = [], seen = new Set();
  $(selector).each((_, el) => {
    const a = $(el).is("a") ? $(el) : $(el).find("a[href]").first();
    if (!a.length) return;
    const href = absolute(a.attr("href"));
    const id = queryId(href, "id");
    if (!id || !/details\.php/i.test(href) || seen.has(id)) return;
    const name = a.find("h1,h2,h3,h4,.title,.novel-title").first().text().trim() || a.attr("title") || a.text().trim();
    if (!name) return;
    const img = a.find("img").first();
    seen.add(id);
    result.push({ name, path: `${BASE}/views/novel/details.php?id=${id}`, cover: absolute(img.attr("src") || img.attr("data-src")) || null });
  });
  return result;
}

const plugin = {
  id: "novlar",
  name: "نوفلار",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page, options) {
    const p = Math.max(1, Number(page) || 1);
    const url = `${BASE}/views/index.php?page=${p}${options && options.showLatestNovels ? "&sort=latest" : ""}`;
    const $ = await loadPage(url);
    return novelsFrom($, 'a[href*="details.php?id="]');
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const candidates = [
      `${BASE}/views/search.php?q=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/views/index.php?search=${encodeURIComponent(q)}&page=${p}`,
      `${BASE}/views/index.php?q=${encodeURIComponent(q)}&page=${p}`,
    ];
    let lastError;
    for (const url of candidates) {
      try {
        const $ = await loadPage(url);
        const items = novelsFrom($, 'a[href*="details.php?id="]');
        if (items.length) return items;
        lastError = new Error("لم يعثر نوفلار على روايات مطابقة.");
      } catch (error) { lastError = error; }
    }
    throw lastError || new Error("تعذر البحث في نوفلار.");
  },

  async parseNovel(path) {
    const url = absolute(path);
    const id = queryId(url, "id");
    if (!id) throw new Error("رابط رواية نوفلار غير صالح.");
    const $ = await loadPage(`${BASE}/views/novel/details.php?id=${id}`);
    const name = $("h1").first().text().trim() || $("h2").first().text().trim();
    if (!name) throw new Error("لم أجد صفحة الرواية في نوفلار.");
    const chapters = [], seen = new Set();
    $("a[href*='read.php?post_id=']").each((_, el) => {
      const a = $(el), href = absolute(a.attr("href")), postId = queryId(href, "post_id");
      const label = a.text().trim() || a.attr("title") || "";
      if (!postId || seen.has(postId) || !label) return;
      seen.add(postId);
      chapters.push({ name: label, path: `${BASE}/views/novel/read.php?post_id=${postId}`, chapterNumber: number(label) });
    });
    const text = $("body").text();
    const image = $("img[alt*='غلاف'],.cover img,main img").first().attr("src");
    return {
      path: `${BASE}/views/novel/details.php?id=${id}`,
      name, cover: absolute(image) || null,
      summary: $("#description,.description,.novel-description").first().text().trim() || $("body").text().split("الملخص")[1]?.split("تفاصيل النشر")[0]?.trim() || null,
      author: $("a[href*='author'],.author").first().text().trim() || null,
      genres: $("a[href*='category'],a[href*='genre']").toArray().map(el => $(el).text().trim()).filter(Boolean).join(", ") || null,
      status: /مكتملة|مكتمل/.test(text) ? "مكتمل" : /مستمرة|مستمر/.test(text) ? "مستمر" : null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const url = absolute(path);
    if (!queryId(url, "post_id")) throw new Error("رابط فصل نوفلار غير صالح.");
    const $ = await loadPage(url);
    const selectors = [".chapter-content", "#chapter-content", ".reading-content", ".reader-content", ".post-content", "article", "main", ".container"];
    let content = null, bestLength = 0;
    for (const selector of selectors) {
      $(selector).each((_, el) => {
        const node = $(el), length = node.text().trim().length;
        if (length > bestLength && length > 300) { bestLength = length; content = node; }
      });
    }
    if (!content) throw new Error("لم أستطع تحديد نص الفصل في صفحة نوفلار.");
    content.find("script,style,nav,header,footer,button,form,.comments,.reactions,.chapter-list,.sidebar,iframe").remove();
    return content.html();
  },
};

module.exports = plugin;
