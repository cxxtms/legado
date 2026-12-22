package io.legado.app.lib.webdav

// expect/actual: fillInStackTrace 抑制栈捕获是 JVM-only override, native actual 为普通类
expect open class WebDavException(msg: String) : Exception

class ObjectNotFoundException(msg: String) : WebDavException(msg)

/** 服务器只回 404、没有给出 ObjectNotFound 说明 (多数自建服务)。 */
class HttpNotFoundException(msg: String) : WebDavException(msg)

/** 远端没有该文件或目录, 区别于没连上、没权限等失败。 */
val WebDavException.isNotFound: Boolean
    get() = this is ObjectNotFoundException || this is HttpNotFoundException
