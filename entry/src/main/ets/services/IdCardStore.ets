/**
 * 证件数据库操作层
 * 对应 Android IdCardDao + IdCardRepository 数据部分
 */
import { relationalStore } from '@kit.ArkData'
import { RDBHelper } from '../common/storage/RDBHelper'
import { IdCardModel, SyncStatus, generateId } from '../models/index'

const TABLE_NAME = 'id_cards'

export class IdCardStore {
  private static instance: IdCardStore | null = null

  static getInstance(): IdCardStore {
    if (!IdCardStore.instance) {
      IdCardStore.instance = new IdCardStore()
    }
    return IdCardStore.instance
  }

  /**
   * 插入证件记录
   */
  async insert(entity: IdCardModel): Promise<void> {
    const values: relationalStore.ValuesBucket = {
      'id': entity.id,
      'title': entity.title,
      'image_paths': entity.imagePaths,
      'thumb_paths': entity.thumbPaths || null,
      'page_count': entity.pageCount,
      'file_size': entity.fileSize,
      'created_at': entity.createdAt,
      'updated_at': entity.updatedAt,
      'card_type': entity.cardType,
      'remote_id': entity.remoteId || null,
      'sync_status': entity.syncStatus
    }
    await RDBHelper.insert(TABLE_NAME, values)
  }

  /**
   * 更新证件记录
   */
  async update(entity: IdCardModel): Promise<void> {
    const values: relationalStore.ValuesBucket = {
      'title': entity.title,
      'image_paths': entity.imagePaths,
      'thumb_paths': entity.thumbPaths || null,
      'page_count': entity.pageCount,
      'file_size': entity.fileSize,
      'updated_at': entity.updatedAt,
      'card_type': entity.cardType,
      'remote_id': entity.remoteId || null,
      'sync_status': entity.syncStatus
    }
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.equalTo('id', entity.id)
    await RDBHelper.update(values, predicates)
  }

  /**
   * 获取所有证件（按更新时间倒序）
   */
  async getAll(): Promise<IdCardModel[]> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.orderByDesc('updated_at')
    const resultSet = await RDBHelper.query(predicates)
    return this.parseResultSet(resultSet)
  }

  /**
   * 按 ID 查询
   */
  async getById(id: string): Promise<IdCardModel | null> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.equalTo('id', id)
    const resultSet = await RDBHelper.query(predicates)
    const list = this.parseResultSet(resultSet)
    return list.length > 0 ? list[0] : null
  }

  /**
   * 按证件类型查询
   */
  async getByCardType(cardType: string): Promise<IdCardModel[]> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.equalTo('card_type', cardType)
    predicates.orderByDesc('updated_at')
    const resultSet = await RDBHelper.query(predicates)
    return this.parseResultSet(resultSet)
  }

  /**
   * 获取最近记录
   */
  async getRecent(limit: number): Promise<IdCardModel[]> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.orderByDesc('updated_at')
    predicates.limitAs(limit)
    const resultSet = await RDBHelper.query(predicates)
    return this.parseResultSet(resultSet)
  }

  /**
   * 按标题搜索
   */
  async search(query: string): Promise<IdCardModel[]> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.like('title', `%${query}%`)
    predicates.orderByDesc('updated_at')
    const resultSet = await RDBHelper.query(predicates)
    return this.parseResultSet(resultSet)
  }

  /**
   * 删除证件
   */
  async deleteById(id: string): Promise<void> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.equalTo('id', id)
    await RDBHelper.delete(predicates)
  }

  /**
   * 批量删除
   */
  async deleteByIds(ids: string[]): Promise<void> {
    const predicates = new relationalStore.RdbPredicates(TABLE_NAME)
    predicates.in('id', ids)
    await RDBHelper.delete(predicates)
  }

  /**
   * 获取总数
   */
  async getCount(): Promise<number> {
    const resultSet = await RDBHelper.querySql(`SELECT COUNT(*) as cnt FROM ${TABLE_NAME}`)
    let count = 0
    if (resultSet.goToFirstRow()) {
      count = resultSet.getLong(resultSet.getColumnIndex('cnt'))
    }
    resultSet.close()
    return count
  }

  /**
   * 按类型统计数量
   */
  async getCountByCardType(cardType: string): Promise<number> {
    const resultSet = await RDBHelper.querySql(
      `SELECT COUNT(*) as cnt FROM ${TABLE_NAME} WHERE card_type = ?`,
      [cardType]
    )
    let count = 0
    if (resultSet.goToFirstRow()) {
      count = resultSet.getLong(resultSet.getColumnIndex('cnt'))
    }
    resultSet.close()
    return count
  }

  /**
   * 获取各类型数量统计
   */
  async getCardTypeCounts(): Promise<Map<string, number>> {
    const resultSet = await RDBHelper.querySql(
      `SELECT card_type, COUNT(*) as cnt FROM ${TABLE_NAME} GROUP BY card_type`
    )
    const counts = new Map<string, number>()
    while (resultSet.goToNextRow()) {
      const cardType = resultSet.getString(resultSet.getColumnIndex('card_type'))
      const count = resultSet.getLong(resultSet.getColumnIndex('cnt'))
      counts.set(cardType, count)
    }
    resultSet.close()
    return counts
  }

  /**
   * 解析 ResultSet 为 IdCardModel 列表
   */
  private parseResultSet(resultSet: relationalStore.ResultSet): IdCardModel[] {
    const list: IdCardModel[] = []
    while (resultSet.goToNextRow()) {
      list.push({
        id: resultSet.getString(resultSet.getColumnIndex('id')),
        title: resultSet.getString(resultSet.getColumnIndex('title')),
        imagePaths: resultSet.getString(resultSet.getColumnIndex('image_paths')),
        thumbPaths: resultSet.isColumnNull(resultSet.getColumnIndex('thumb_paths'))
          ? undefined : resultSet.getString(resultSet.getColumnIndex('thumb_paths')),
        pageCount: resultSet.getLong(resultSet.getColumnIndex('page_count')),
        fileSize: resultSet.getLong(resultSet.getColumnIndex('file_size')),
        createdAt: resultSet.getLong(resultSet.getColumnIndex('created_at')),
        updatedAt: resultSet.getLong(resultSet.getColumnIndex('updated_at')),
        cardType: resultSet.getString(resultSet.getColumnIndex('card_type')),
        remoteId: resultSet.isColumnNull(resultSet.getColumnIndex('remote_id'))
          ? undefined : resultSet.getLong(resultSet.getColumnIndex('remote_id')),
        syncStatus: resultSet.getString(resultSet.getColumnIndex('sync_status')) as SyncStatus
      })
    }
    resultSet.close()
    return list
  }
}

export const idCardStore = IdCardStore.getInstance()
