import test from 'node:test'
import assert from 'node:assert/strict'
import { diagnoseAccount } from '../src/views/account/accountHealth.ts'

const funds = [4, 2, 5, 1, 3].map((risk, i) => ({ code: 'F0' + (i + 1), risk_level: 'R' + risk }))
function snapshot(weights, cashWeight = 0, target = [.45, .35, 0, 0, .20]) {
  const rows = funds.map(({code}, i) => {
    const actualWeight = weights[i] ?? 0
    const targetWeight = target[i] ?? 0
    const deviationWeight = targetWeight - actualWeight
    return { fundCode: code, fundName: code, actualWeight, targetWeight, actualAmount: actualWeight * 10000,
      deviationWeight, deviationAmount: 10000 * deviationWeight,
      status: actualWeight === 0 ? (targetWeight ? 'MISSING' : 'BALANCED') : targetWeight ? 'HELD' : 'EXTRA' }
  })
  return { totalAssets: 10000, cashWeight, rows }
}

test('104 的配置、分散度、风险与资金利用率', () => {
  const preview = snapshot([.1,.8,0,0,.1])
  const h = diagnoseAccount(preview, funds)
  assert.equal(h.score, 70)
  assert.deepEqual(h.metrics.map(m => Math.round(m.ratio * 100)), [55,65,80,100])
  assert.equal(h.largest.fundCode, 'F02')
  assert.equal(h.opposite.fundCode, 'F01')
  assert.equal(preview.rows[0].fundCode, 'F01')
})

test('102 同时识别非目标和缺失基金', () => {
  const h = diagnoseAccount(snapshot([0,.5,.5]), funds)
  assert.deepEqual(h.extra, ['F03'])
  assert.deepEqual(h.absent, ['F01','F05'])
  assert.equal(Math.round(h.deviation * 100), 65)
})

test('自定义目标与持仓一致', () => {
  const target = [.1,.8,0,0,.1]
  const h = diagnoseAccount(snapshot(target,0,target), funds)
  assert.equal(h.score, 100)
  assert.equal(h.largest, undefined)
})

test('只持有现金、零资产及无效目标均不打分', () => {
  assert.equal(diagnoseAccount(snapshot([],1), funds).state, 'cash')
  assert.equal(diagnoseAccount({...snapshot([]), totalAssets:0}, funds).state, 'empty')
  assert.equal(diagnoseAccount(snapshot([1],0,[.5]), funds).state, 'invalid')
})

test('现金计入偏离度，不影响已投资部分的风险或集中度', () => {
  const h = diagnoseAccount(snapshot([.225,.175,0,0,.1],.5), funds)
  assert.equal(h.deviation, .5)
  assert.deepEqual(h.metrics.map(m => m.ratio), [.5,1,1,.5])
})

test('缺风险数据不编造评分，仍提供偏离诊断', () => {
  const h = diagnoseAccount(snapshot([.2,.6,0,0,.2]), funds.slice(1))
  assert.equal(h.score, null)
  assert.deepEqual(h.missing, ['F01'])
  assert.equal(h.metrics[2].ratio, null)
  assert.equal(h.deviation, .25)
})
