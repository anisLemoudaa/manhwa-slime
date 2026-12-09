const cheerio = require("cheerio");
const { fetchApi } = require("@libs/fetch");

const BASE = "https://www.anfasalrawi.com";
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
  const match = text.match(/(?:الفصل|فصل|chapter|ch\.?|part|الجزء)\s*[:：#-]?\s*(\d+(?:\.\d+)?)/i) || text.match(/\d+(?:\.\d+)?/);
  return match ? Number(match[1] || match[0]) : undefined;
}
async function loadPage(url) {
  const response = await fetchApi(url);
  if (!response.ok) throw new Error(`تعذر تحميل أنفاس الراوي: HTTP ${response.status}`);
  return cheerio.load(await response.text());
}
function postTitle($, anchor) {
  const a = $(anchor);
  return a.closest("article,.post,.blog-post").find("h1,h2,h3,.post-title,.entry-title").first().text().trim() || a.text().trim() || a.attr("title") || "";
}
function seriesName(title) {
  return String(title || "")
    .replace(/\s*[|–—-]?\s*(?:الفصل|فصل|chapter|ch\.?|part|الجزء)\s*[:：#-]?\s*[\d٠-٩۰-۹]+[\s\S]*$/i, "")
    .replace(/\s*[|–—-]+\s*$/, "")
    .trim();
}
function postsFrom($) {
  const posts = [], seen = new Set();
  $('a[href$=".html"],a[href*=".html?"]').each((_, el) => {
    const a = $(el), href = absolute(a.attr("href"));
    if (!/^https:\/\/www\.anfasalrawi\.com\/\d{4}\/\d{2}\//i.test(href) || seen.has(href)) return;
    const title = postTitle($, a);
    if (!title) return;
    seen.add(href);
    posts.push({ name: title, path: href });
  });
  return posts;
}
function seriesFromPosts(posts, query) {
  const grouped = new Map();
  posts.forEach(post => {
    const title = seriesName(post.name) || post.name;
    const key = title.toLocaleLowerCase();
    if (!key) return;
    if (!grouped.has(key)) grouped.set(key, { name: title, posts: [] });
    grouped.get(key).posts.push(post);
  });
  const needle = String(query || "").trim().toLocaleLowerCase();
  return Array.from(grouped.values())
    .filter(group => !needle || group.name.toLocaleLowerCase().includes(needle) || group.posts.some(post => post.name.toLocaleLowerCase().includes(needle)))
    .map(group => ({
      name: group.name,
      path: `${BASE}/?msl_novel=${encodeURIComponent(group.name)}`,
      cover: null,
    }));
}
function novelQuery(path) {
  const match = String(path || "").match(/[?&]msl_novel=([^&]+)/);
  if (!match) return "";
  try { return decodeURIComponent(match[1].replace(/\+/g, "%20")); } catch (_) { return match[1]; }
}

const plugin = {
  id: "anfasalrawi",
  name: "أنفاس الراوي",
  site: BASE,
  lang: "ar",
  version: "1.0.0",

  async popularNovels(page) {
    const p = Math.max(1, Number(page) || 1);
    const $ = await loadPage(`${BASE}/?max-results=${Math.min(100, 30 * p)}`);
    return seriesFromPosts(postsFrom($));
  },

  async searchNovels(query, page) {
    const q = String(query || "").trim();
    if (!q) return [];
    const p = Math.max(1, Number(page) || 1);
    const $ = await loadPage(`${BASE}/search?q=${encodeURIComponent(q)}&max-results=${Math.min(100, 30 * p)}`);
    return seriesFromPosts(postsFrom($), q);
  },

  async parseNovel(path) {
    const title = novelQuery(path);
    if (!title) throw new Error("رابط سلسلة أنفاس الراوي غير صالح.");
    const $ = await loadPage(`${BASE}/search?q=${encodeURIComponent(title)}&max-results=100`);
    const posts = postsFrom($).filter(post => seriesName(post.name).toLocaleLowerCase() === title.toLocaleLowerCase() || post.name.toLocaleLowerCase().includes(title.toLocaleLowerCase()));
    const chapters = posts.map(post => ({ name: post.name, path: post.path, chapterNumber: number(post.name) }));
    if (!chapters.length) throw new Error("لم أعثر على فصول لهذه السلسلة في أنفاس الراوي.");
    return {
      path, name: title,
      summary: $(".post-body,.entry-content").first().text().trim().slice(0, 700) || null,
      chapters, totalPages: 1,
    };
  },

  async parseChapter(path) {
    const $ = await loadPage(absolute(path));
    const selectors = [".post-body", ".entry-content", ".post-content", "article .post-body", "article", "main"];
    let content = null, best = 0;
    for (const selector of selectors) {
      $(selector).each((_, el) => {
        const node = $(el), len = node.text().trim().length;
        if (len > best && len > 250) { best = len; content = node; }
      });
    }
    if (!content) throw new Error("لم أجد نص الفصل في منشور أنفاس الراوي.");
    content.find("script,style,nav,header,footer,iframe,.comments,.post-share-buttons").remove();
    return content.html();
  },
};

module.exports = plugin;
