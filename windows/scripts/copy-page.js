// Uses the very same exam page as the Android app, so all devices behave identically.
const fs = require("fs"), path = require("path");
const src = path.join(__dirname, "..", "..", "app", "src", "main", "assets", "exam.html");
const dst = path.join(__dirname, "..", "src", "ui", "exam.html");
fs.copyFileSync(src, dst);
console.log("Copied exam page:", dst);
