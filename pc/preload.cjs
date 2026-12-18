const {contextBridge, ipcRenderer} = require('electron')
contextBridge.exposeInMainWorld('ring', {
  save: (format,bytes) => ipcRenderer.invoke('save',format,bytes),
  send: line => ipcRenderer.invoke('ring',line),
  window: op => ipcRenderer.send('window',op)
})
