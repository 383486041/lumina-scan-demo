/**
 * 关系型数据库封装
 * 基于 @ohos.data.relationalStore 封装
 * 替代 Android Room
 */
import { relationalStore } from '@kit.ArkData'
import { common } from '@kit.AbilityKit'
import { DB_CONFIG } from '../Constants'

/**
 * 数据库配置
 */
const STORE_CONFIG: relationalStore.StoreConfig = {
  name: DB_CONFIG.DB_NAME + '.db',
  securityLevel: relationalStore.SecurityLevel.S1,
}

/**
 * RDB 数据库帮助类
 */
export class RDBHelper {
  private static store: relationalStore.RdbStore | null = null
  private static isInitialized: boolean = false

  /**
   * 初始化数据库
   * @param context 上下文
   */
  static async init(context: common.UIAbilityContext): Promise<void> {
    if (RDBHelper.isInitialized && RDBHelper.store) {
      return
    }

    try {
      RDBHelper.store = await relationalStore.getRdbStore(context, STORE_CONFIG)
      await RDBHelper.createTables()
      RDBHelper.isInitialized = true
      console.info('[RDBHelper] Database initialized successfully')
    } catch (err) {
      console.error(`[RDBHelper] Init failed: ${JSON.stringify(err)}`)
      throw new Error(`[RDBHelper] Init failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 获取数据库实例
   */
  static getStore(): relationalStore.RdbStore {
    if (!RDBHelper.store) {
      throw new Error('[RDBHelper] Database not initialized. Call init() first.')
    }
    return RDBHelper.store
  }

  /**
   * 创建所有表
   */
  private static async createTables(): Promise<void> {
    const store = RDBHelper.getStore()

    try {
      // documents 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS documents (
          id TEXT PRIMARY KEY,
          title TEXT NOT NULL,
          folder_id TEXT,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL,
          page_count INTEGER DEFAULT 0,
          file_size INTEGER DEFAULT 0,
          thumbnail_path TEXT,
          doc_type TEXT DEFAULT 'image',
          ocr_content TEXT,
          is_favorite INTEGER DEFAULT 0,
          is_deleted INTEGER DEFAULT 0,
          deleted_at INTEGER,
          sync_status TEXT DEFAULT 'pending',
          cloud_id INTEGER,
          cloud_updated_at INTEGER,
          is_synced INTEGER DEFAULT 0,
          is_dirty INTEGER DEFAULT 0,
          sync_error TEXT,
          sync_retry_count INTEGER DEFAULT 0,
          source TEXT DEFAULT 'local',
          file_url TEXT,
          cover_url TEXT,
          preview_url TEXT,
          file_format TEXT
        )
      `)
      await RDBHelper.ensureDocumentColumns(store)

      // pages 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS pages (
          id TEXT PRIMARY KEY,
          document_id TEXT NOT NULL,
          image_path TEXT NOT NULL,
          thumb_path TEXT,
          page_order INTEGER NOT NULL,
          filter_mode TEXT DEFAULT 'NONE',
          polygon TEXT,
          cloud_id INTEGER,
          oss_url TEXT,
          oss_thumbnail_url TEXT,
          is_downloaded INTEGER DEFAULT 1,
          sync_status TEXT DEFAULT 'pending',
          is_dirty INTEGER DEFAULT 0,
          cloud_updated_at INTEGER,
          original_url TEXT,
          processed_url TEXT,
          FOREIGN KEY (document_id) REFERENCES documents(id) ON DELETE CASCADE
        )
      `)
      await RDBHelper.ensurePageColumns(store)

      // folders 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS folders (
          id TEXT PRIMARY KEY,
          name TEXT NOT NULL,
          parent_id TEXT,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL,
          document_count INTEGER DEFAULT 0,
          color TEXT,
          is_system_folder INTEGER DEFAULT 0,
          is_synced INTEGER DEFAULT 0,
          cloud_updated_at INTEGER
        )
      `)
      await RDBHelper.ensureFolderColumns(store)

      // text_extracts 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS text_extracts (
          id TEXT PRIMARY KEY,
          title TEXT NOT NULL,
          image_path TEXT NOT NULL,
          thumb_path TEXT,
          ocr_content TEXT NOT NULL,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL
        )
      `)

      // id_cards 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS id_cards (
          id TEXT PRIMARY KEY,
          title TEXT NOT NULL,
          image_paths TEXT NOT NULL,
          thumb_paths TEXT,
          page_count INTEGER DEFAULT 1,
          file_size INTEGER DEFAULT 0,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL,
          card_type TEXT DEFAULT 'certificate_general',
          remote_id INTEGER,
          sync_status TEXT DEFAULT 'pending'
        )
      `)

      // users 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS users (
          id TEXT PRIMARY KEY,
          phone TEXT,
          nickname TEXT,
          avatar_url TEXT,
          is_vip INTEGER DEFAULT 0,
          vip_expire_time INTEGER,
          created_at INTEGER NOT NULL,
          updated_at INTEGER NOT NULL
        )
      `)

      // sync_queue 表
      await store.executeSql(`
        CREATE TABLE IF NOT EXISTS sync_queue (
          id TEXT PRIMARY KEY,
          entity_type TEXT NOT NULL,
          entity_id TEXT NOT NULL,
          action TEXT NOT NULL,
          priority INTEGER DEFAULT 0,
          retry_count INTEGER DEFAULT 0,
          max_retries INTEGER DEFAULT 3,
          created_at INTEGER NOT NULL,
          scheduled_at INTEGER,
          last_error TEXT,
          status TEXT DEFAULT 'pending'
        )
      `)

      // 创建索引
      await store.executeSql('CREATE INDEX IF NOT EXISTS idx_documents_folder ON documents(folder_id)')
      await store.executeSql('CREATE INDEX IF NOT EXISTS idx_documents_created ON documents(created_at DESC)')
      await store.executeSql('CREATE INDEX IF NOT EXISTS idx_pages_document ON pages(document_id)')
      await store.executeSql('CREATE INDEX IF NOT EXISTS idx_text_extracts_created ON text_extracts(created_at DESC)')

      console.info('[RDBHelper] Tables created successfully')
    } catch (err) {
      console.error(`[RDBHelper] createTables failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  private static async ensureFolderColumns(store: relationalStore.RdbStore): Promise<void> {
    const sqlList: string[] = [
      'ALTER TABLE folders ADD COLUMN document_count INTEGER DEFAULT 0'
    ]
    for (const sql of sqlList) {
      try {
        await store.executeSql(sql)
      } catch (_err) {
        // 兼容已有列场景
      }
    }
  }

  private static async ensureDocumentColumns(store: relationalStore.RdbStore): Promise<void> {
    const sqlList: string[] = [
      "ALTER TABLE documents ADD COLUMN source TEXT DEFAULT 'local'",
      'ALTER TABLE documents ADD COLUMN file_url TEXT',
      'ALTER TABLE documents ADD COLUMN cover_url TEXT',
      'ALTER TABLE documents ADD COLUMN preview_url TEXT',
      'ALTER TABLE documents ADD COLUMN file_format TEXT',
      'ALTER TABLE documents ADD COLUMN id_photo_id INTEGER'
    ]

    for (const sql of sqlList) {
      try {
        await store.executeSql(sql)
      } catch (_err) {
        // 兼容已有列场景
      }
    }
  }

  private static async ensurePageColumns(store: relationalStore.RdbStore): Promise<void> {
    const sqlList: string[] = [
      'ALTER TABLE pages ADD COLUMN original_url TEXT',
      'ALTER TABLE pages ADD COLUMN processed_url TEXT'
    ]

    for (const sql of sqlList) {
      try {
        await store.executeSql(sql)
      } catch (_err) {
        // 兼容已有列场景
      }
    }
  }

  /**
   * 执行查询
   */
  static async query(predicates: relationalStore.RdbPredicates, columns?: string[]): Promise<relationalStore.ResultSet> {
    try {
      const store = RDBHelper.getStore()
      return await store.query(predicates, columns)
    } catch (err) {
      console.error(`[RDBHelper] query failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 执行原始 SQL 查询
   */
  static async querySql(sql: string, bindArgs?: relationalStore.ValueType[]): Promise<relationalStore.ResultSet> {
    try {
      const store = RDBHelper.getStore()
      return await store.querySql(sql, bindArgs)
    } catch (err) {
      console.error(`[RDBHelper] querySql failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 插入数据
   */
  static async insert(table: string, values: relationalStore.ValuesBucket): Promise<number> {
    try {
      const store = RDBHelper.getStore()
      return await store.insert(table, values)
    } catch (err) {
      console.error(`[RDBHelper] insert into ${table} failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 批量插入
   */
  static async batchInsert(table: string, values: relationalStore.ValuesBucket[]): Promise<number> {
    try {
      const store = RDBHelper.getStore()
      return await store.batchInsert(table, values)
    } catch (err) {
      console.error(`[RDBHelper] batchInsert into ${table} failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 更新数据
   */
  static async update(values: relationalStore.ValuesBucket, predicates: relationalStore.RdbPredicates): Promise<number> {
    try {
      const store = RDBHelper.getStore()
      return await store.update(values, predicates)
    } catch (err) {
      console.error(`[RDBHelper] update failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 删除数据
   */
  static async delete(predicates: relationalStore.RdbPredicates): Promise<number> {
    try {
      const store = RDBHelper.getStore()
      return await store.delete(predicates)
    } catch (err) {
      console.error(`[RDBHelper] delete failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 执行 SQL
   */
  static async executeSql(sql: string, bindArgs?: relationalStore.ValueType[]): Promise<void> {
    try {
      const store = RDBHelper.getStore()
      await store.executeSql(sql, bindArgs)
    } catch (err) {
      console.error(`[RDBHelper] executeSql failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 开启事务
   */
  static async beginTransaction(): Promise<void> {
    try {
      const store = RDBHelper.getStore()
      await store.beginTransaction()
    } catch (err) {
      console.error(`[RDBHelper] beginTransaction failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 提交事务
   */
  static async commit(): Promise<void> {
    try {
      const store = RDBHelper.getStore()
      await store.commit()
    } catch (err) {
      console.error(`[RDBHelper] commit failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }

  /**
   * 回滚事务
   */
  static async rollback(): Promise<void> {
    try {
      const store = RDBHelper.getStore()
      await store.rollBack()
    } catch (err) {
      console.error(`[RDBHelper] rollback failed: ${JSON.stringify(err)}`)
      throw (err instanceof Error ? err : new Error(String(err)))
    }
  }
}
