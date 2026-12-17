/**
 * @name Luma 离线兼容测试
 * @version 1.0
 * @author Luma
 * @description 仅供接口测试，返回 example.invalid 占位地址。
 */
const { on, send, EVENT_NAMES } = globalThis.lx
on(EVENT_NAMES.request, async ({ source, action, info }) => {
  if (action === 'musicUrl') return 'https://example.invalid/' + source + '/' + info.musicInfo.songmid + '/' + info.type
  if (action === 'lyric') return { lyric: '[00:01.00]Hello', tlyric: '[00:01.00]你好' }
  if (action === 'pic') return 'https://example.invalid/art.jpg'
  throw Error('Unsupported')
})
send(EVENT_NAMES.inited, { status:true, sources:{
  wy:{ name:'网易云',type:'music',actions:['musicUrl','lyric','pic'],qualitys:['128k','320k','flac'] }
}})
