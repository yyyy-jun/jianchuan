const { app, BrowserWindow, Menu, Tray, dialog, nativeImage, shell } = require('electron')
const fs = require('node:fs')
const path = require('node:path')
const { registerArchiveIpc } = require('./archive.js')
const { registerUpdaterIpc, autoCheckOnStartup } = require('./updater.js')

/**
 * 简传 Windows 桌面客户端主进程
 *
 * 加载 frontend 桌面模式构建产物（desktop/web）；
 * 点击窗口关闭按钮时可选择「最小化到托盘」或「退出简传」，可选记住选择。
 */

/** 只允许运行一个实例，重复启动时唤起已有窗口 */
const gotLock = app.requestSingleInstanceLock()
if (!gotLock) {
  app.quit()
}

/** 托盘图标（32x32 PNG：蓝色圆角底 + 白色对话气泡），内联避免额外打包资源 */
const TRAY_ICON_BASE64 =
  'iVBORw0KGgoAAAANSUhEUgAAACAAAAAgCAYAAABzenr0AAAAfElEQVR42u2Xyw3AIAxDGY1JuypdgCKHOIlRscQFCb13QPm0pp7+jOE5JVCXTBQckoiGLyWy4J8S/xZAH6ExS7DAVhFIwJuzBVihCMzud+6uwLl/oETg1gGJUrwjkNKMqC3ZKpA+E4TDUYGykYwNL5+MdRcTidVMYjnNzAt2ESD3GoDWygAAAABJRU5ErkJggg=='

let mainWindow = null
let tray = null
/** 主动退出（托盘退出 / 安装更新）时为 true，此时放行窗口 close */
let isQuitting = false
let closeDialogOpen = false
let trayBalloonShown = false

// ========== 关闭按钮行为配置：userData/window-settings.json ==========

function windowSettingsPath() {
  return path.join(app.getPath('userData'), 'window-settings.json')
}

function loadWindowSettings() {
  try {
    const raw = JSON.parse(fs.readFileSync(windowSettingsPath(), 'utf8'))
    if (raw && ['ask', 'tray', 'quit'].includes(raw.closeAction)) {
      return { closeAction: raw.closeAction }
    }
  } catch {
    /* 首次运行无配置 */
  }
  return { closeAction: 'ask' }
}

function saveWindowSettings(patch) {
  const next = { ...loadWindowSettings(), ...patch }
  try {
    fs.mkdirSync(path.dirname(windowSettingsPath()), { recursive: true })
    fs.writeFileSync(windowSettingsPath(), JSON.stringify(next, null, 2), 'utf8')
  } catch (e) {
    console.warn('[简传] 保存窗口设置失败:', e.message)
  }
  if (tray) tray.setContextMenu(buildTrayMenu())
  return next
}

// ========== 托盘 ==========

function showMainWindow() {
  if (!mainWindow) return
  if (mainWindow.isMinimized()) mainWindow.restore()
  if (!mainWindow.isVisible()) mainWindow.show()
  mainWindow.focus()
}

function quitApp() {
  isQuitting = true
  app.quit()
}

function buildTrayMenu() {
  const { closeAction } = loadWindowSettings()
  return Menu.buildFromTemplate([
    { label: '打开简传', click: () => showMainWindow() },
    { type: 'separator' },
    { label: '点击关闭按钮时', enabled: false },
    {
      label: '每次询问',
      type: 'radio',
      checked: closeAction === 'ask',
      click: () => saveWindowSettings({ closeAction: 'ask' })
    },
    {
      label: '最小化到托盘',
      type: 'radio',
      checked: closeAction === 'tray',
      click: () => saveWindowSettings({ closeAction: 'tray' })
    },
    {
      label: '退出简传',
      type: 'radio',
      checked: closeAction === 'quit',
      click: () => saveWindowSettings({ closeAction: 'quit' })
    },
    { type: 'separator' },
    { label: '退出简传', click: () => quitApp() }
  ])
}

function ensureTray() {
  if (tray) return tray
  try {
    const icon = nativeImage.createFromDataURL('data:image/png;base64,' + TRAY_ICON_BASE64)
    tray = new Tray(icon.resize({ width: 16, height: 16 }))
    tray.setToolTip('简传')
    tray.setContextMenu(buildTrayMenu())
    tray.on('click', () => showMainWindow())
    tray.on('double-click', () => showMainWindow())
  } catch (e) {
    console.warn('[简传] 创建托盘图标失败:', e.message)
  }
  return tray
}

function hideToTray() {
  ensureTray()
  if (mainWindow) mainWindow.hide()
  // 第一次隐藏时给个系统气泡提示，避免用户以为程序已退出
  if (process.platform === 'win32' && tray && !trayBalloonShown) {
    trayBalloonShown = true
    try {
      tray.displayBalloon({
        iconType: 'info',
        title: '简传仍在后台运行',
        content: '点击任务栏右下角的托盘图标可重新打开简传。'
      })
    } catch {
      /* 部分系统不支持气泡，忽略 */
    }
  }
}

// ========== 关闭按钮：询问 / 最小化到托盘 / 退出 ==========

function handleWindowClose(event) {
  if (isQuitting) return
  const { closeAction } = loadWindowSettings()
  if (closeAction === 'tray') {
    event.preventDefault()
    hideToTray()
    return
  }
  if (closeAction === 'quit') return
  event.preventDefault()
  if (closeDialogOpen) return
  closeDialogOpen = true
  dialog
    .showMessageBox(mainWindow, {
      type: 'question',
      title: '关闭简传',
      message: '要最小化到托盘，还是退出简传？',
      detail: '最小化到托盘：简传继续在后台运行并接收消息，点击托盘图标可重新打开。\n退出简传：完全关闭程序，将不再接收消息。',
      buttons: ['最小化到托盘', '退出简传', '取消'],
      defaultId: 0,
      cancelId: 2,
      noLink: true,
      checkboxLabel: '记住我的选择（之后可在托盘右键菜单中修改）',
      checkboxChecked: false
    })
    .then(({ response, checkboxChecked }) => {
      closeDialogOpen = false
      if (response === 0) {
        if (checkboxChecked) saveWindowSettings({ closeAction: 'tray' })
        hideToTray()
      } else if (response === 1) {
        if (checkboxChecked) saveWindowSettings({ closeAction: 'quit' })
        quitApp()
      }
    })
    .catch(() => {
      closeDialogOpen = false
    })
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 860,
    minWidth: 1024,
    minHeight: 680,
    title: '简传',
    autoHideMenuBar: true,
    backgroundColor: '#ffffff',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true
    }
  })

  mainWindow.loadFile(path.join(__dirname, 'web', 'index.html'))

  // 页面内 target=_blank / window.open 一律交给系统浏览器
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('http://') || url.startsWith('https://')) shell.openExternal(url)
    return { action: 'deny' }
  })

  // 阻止窗口本身被导航到外部网址（本地 hash 路由不受影响）
  mainWindow.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('file://')) {
      event.preventDefault()
      shell.openExternal(url)
    }
  })

  mainWindow.on('close', handleWindowClose)

  mainWindow.on('closed', () => {
    mainWindow = null
  })
}

app.on('before-quit', () => {
  isQuitting = true
})

// 系统关机 / 注销时不要拦截关闭
app.on('session-end', () => {
  isQuitting = true
})

app.on('second-instance', () => {
  showMainWindow()
})

app.whenReady().then(() => {
  registerArchiveIpc()
  registerUpdaterIpc()
  Menu.setApplicationMenu(null)
  createWindow()

  // 窗口加载完成后延迟做一次静默检查（不阻塞启动，不弹强制升级）
  mainWindow.webContents.once('did-finish-load', () => {
    setTimeout(() => {
      autoCheckOnStartup().catch(() => {})
    }, 2500)
  })

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow()
    else showMainWindow()
  })
})

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit()
})
