// Home screen bridge: the page can ask the app to open teacher or student mode.
const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("app", {
  openTeacher: (lang) => ipcRenderer.invoke("open-teacher", lang),
  openStudent: (addr, lang) => ipcRenderer.invoke("open-student", addr, lang),
  discover: () => ipcRenderer.invoke("discover")
});
