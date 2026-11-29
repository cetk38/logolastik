// htmx'i node_modules'tan durağan dosyalar klasörüne kopyalar (CDN kullanılmaz).
import { copyFileSync, mkdirSync } from "node:fs";

const target = "target/classes/static/js";
mkdirSync(target, { recursive: true });
copyFileSync("node_modules/htmx.org/dist/htmx.min.js", `${target}/htmx.min.js`);
