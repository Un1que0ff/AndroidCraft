AndroidCraft - scripts folder
=============================

Everything in this folder is loaded when AndroidCraft starts. Edit any file, then press
"Update" in the browser (it lights up when it sees a change). AndroidCraft saves your
tabs, closes and reopens with the new files.

  ui.html / ui.css / ui.js   the bar (buttons, address bar, bookmarks bar, colours)
  newtab.html                the new tab page ({{SEARCH}} = search engine URL)
  userscripts\*.js           your own scripts, run on every web page
                             - add "// @match https://*.example.com/*" lines to
                               limit a script to some sites
                             - files starting with "_" are ignored
  filters\*.txt              your own ad-block rules (EasyList / uBlock syntax)

If you delete a file here, AndroidCraft uses its built-in copy again (≡ -> Settings -> Update and files -> Copy files puts them back).
