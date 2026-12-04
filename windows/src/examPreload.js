// Bridge for the locked exam window: the exam page tells the app its state
// (join / waiting / running / terminal) so the window can only be closed when it's safe.
const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("examHost", {
  setState: (s) => ipcRenderer.send("exam-state", String(s)),
  quit: () => ipcRenderer.send("exam-quit")
});
