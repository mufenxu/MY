import React, { useState, useEffect, useCallback, useRef } from 'react';
import { Switch, Slider, Spin } from 'antd';
import {
    ThunderboltOutlined,
    ReloadOutlined,
    CheckCircleOutlined,
    CloseCircleOutlined,
    FireOutlined,
    HistoryOutlined,
    DashboardOutlined,
    GlobalOutlined,
    ToolOutlined
} from '@ant-design/icons';
import { message } from '../utils/feedback';
import api from '../utils/api';

// 涂鸦 DP ID 映射
const DP_MAP = {
    POWER: 'switch',
    TEMP_SET: 'temp_set',
    OUT_TEMP: 'OUT_TEMP',
    WATER_OUT: 'WATER_OUT_TEMP',
    WATER_BACK: 'WATER_BACK_TEMP',
    CURRENT: 'RUN_CURRENT',
    VOLTAGE: 'ACIN_VOL',
    FREQ: 'RUN_FREQUENT',
    IPM: 'IPM_TEMP',
    FAULT: 'fault_num',
    RUN_MODE: 'RUN_MODE',
    SET_TANK: 'SET_TANK_TEMP',
    SET_COOL: 'SET_COOL_TEMP',
    TARGET_FREQ: 'TRAGE_FREQUENT',
    MODE: 'mode'
};

const Readout = ({ icon, label, value, unit, foot }) => (
    <div className="heat-pump-stat">
        <span className="heat-pump-stat-label">{icon}{label}</span>
        <span className="heat-pump-stat-copy">
            <span className="heat-pump-stat-value">
                {value}
                {unit ? <span className="heat-pump-unit">{unit}</span> : null}
            </span>
            {foot ? <span className="heat-pump-note">{foot}</span> : null}
        </span>
    </div>
);

const TrendChart = ({ data, loading }) => {
    if (loading) {
        return (
            <div className="chart-placeholder">
                <Spin />
                <span>加载趋势数据…</span>
            </div>
        );
    }
    if (!data || data.length === 0) {
        return (
            <div className="chart-placeholder heat-pump-chart-empty">
                <HistoryOutlined />
                <strong>暂无趋势数据</strong>
                <span>有历史读数后，在这里呈现温度与功率变化</span>
            </div>
        );
    }

    const padding = { top: 20, right: 40, bottom: 30, left: 40 };
    const width = 600;
    const height = 200;
    const graphWidth = width - padding.left - padding.right;
    const graphHeight = height - padding.top - padding.bottom;

    const temps = data.map(d => d.temp).filter(v => v !== null);
    const powers = data.map(d => d.power).filter(v => v !== null);

    const minTemp = Math.min(...temps, 15);
    const maxTemp = Math.max(...temps, 55);
    const maxPower = Math.max(...powers, 1000) * 1.1;

    const getX = (index) => padding.left + (index / Math.max(1, data.length - 1)) * graphWidth;
    const getYTemp = (val) => padding.top + graphHeight - ((val - minTemp) / (maxTemp - minTemp)) * graphHeight;
    const getYPower = (val) => padding.top + graphHeight - (val / maxPower) * graphHeight;

    const tempPath = data.map((d, i) => `${i === 0 ? 'M' : 'L'} ${getX(i)} ${getYTemp(d.temp)}`).join(' ');
    const powerPath = data.map((d, i) => `${i === 0 ? 'M' : 'L'} ${getX(i)} ${getYPower(d.power)}`).join(' ');
    const areaPath = powerPath + ` L ${getX(data.length - 1)} ${padding.top + graphHeight} L ${getX(0)} ${padding.top + graphHeight} Z`;

    return (
        <div className="chart-scroll">
            <svg width="100%" height={height} viewBox={`0 0 ${width} ${height}`} preserveAspectRatio="none" role="img" aria-label="今日水温与功率趋势">
                {[0, 1, 2, 3, 4].map(i => (
                    <line
                        key={i}
                        x1={padding.left}
                        y1={padding.top + (graphHeight / 4) * i}
                        x2={width - padding.right}
                        y2={padding.top + (graphHeight / 4) * i}
                        stroke="var(--line)"
                    />
                ))}

                <path d={areaPath} fill="var(--blue-soft)" />
                <path d={powerPath} fill="none" stroke="var(--blue)" strokeWidth="2" strokeOpacity="0.55" />
                <path d={tempPath} fill="none" stroke="var(--red-text)" strokeWidth="3" strokeLinecap="round" />

                <text x={padding.left - 10} y={padding.top} fill="var(--red-text)" fontSize="10" textAnchor="end">℃</text>
                <text x={width - padding.right + 10} y={padding.top} fill="var(--blue)" fontSize="10">W</text>

                {data.map((d, i) => (i % 8 === 0) && (
                    <text key={i} x={getX(i)} y={height - 5} fill="var(--ink-muted)" fontSize="10" textAnchor="middle">{d.time}</text>
                ))}
            </svg>
        </div>
    );
};

const AirEnergyMonitor = () => {
    const [data, setData] = useState({
        online: false,
        powerOn: false,
        currentTemp: '--',
        targetTemp: '--',
        outdoorTemp: '--',
        waterOutTemp: '--',
        waterBackTemp: '--',
        runFreq: '--',
        acinVol: '--',
        runCurrent: '--',
        ipmTemp: '--',
        mode: '',
        modeLabel: '未知',
        realtimePower: '--',
        copScore: '--',
        loadPercent: 0,
        healthList: [],
        lastUpdated: null
    });
    const [chartData, setChartData] = useState([]);
    const [loading, setLoading] = useState(true);
    const [chartLoading, setChartLoading] = useState(true);
    const [switching, setSwitching] = useState(false);
    const [autoRefresh, setAutoRefresh] = useState(true);
    // 记录拖动开始前的目标温度，下发失败时回滚到它
    const tempBeforeDragRef = useRef(null);

    const parseStatus = useCallback((result) => {
        setData(prevData => {
            const d = { ...prevData };
            d.lastUpdated = Date.now();
            d.online = result.online === true;

            const statusList = result.status || [];
            statusList.forEach(item => {
                let val = item.value;
                // 自动处理缩放 (涂鸦标准协议通常温度为 10倍，电流也是 10倍)
                if (['WATER_OUT_TEMP', 'WATER_BACK_TEMP', 'OUT_TEMP', 'IPM_TEMP', 'WATER_TANK_TEMP', 'RUN_CURRENT'].includes(item.code)) {
                    val = val / 10;
                }

                switch (item.code) {
                    case DP_MAP.POWER: d.powerOn = val === true; break;
                    case DP_MAP.TEMP_SET: d.targetTemp = val; break;
                    case DP_MAP.OUT_TEMP: d.outdoorTemp = val; break;
                    case DP_MAP.WATER_OUT: d.waterOutTemp = val; break;
                    // 设备没有独立的「当前水温」数据点，回水温度同时作为当前水温。
                    // 两者必须在同一个 case 里赋值：同值的 case 只有第一个会命中。
                    case DP_MAP.WATER_BACK: d.currentTemp = val; d.waterBackTemp = val; break;
                    case DP_MAP.CURRENT: d.runCurrent = val; break;
                    case DP_MAP.VOLTAGE: d.acinVol = val; break;
                    case DP_MAP.FREQ: d.runFreq = val; break;
                    case DP_MAP.IPM: d.ipmTemp = val; break;
                    case DP_MAP.MODE:
                        d.mode = val;
                        d.modeLabel = val === 'heating' ? '加热模式' : (val === 'cold' ? '制冷模式' : '自动');
                        break;
                }
            });

            if (!d.online) d.powerOn = false;

            // 功率计算
            const vol = parseFloat(d.acinVol);
            const cur = parseFloat(d.runCurrent);
            if (!isNaN(vol) && !isNaN(cur)) {
                // 系数调整为 0.96 (与小程序一致)
                const p = vol * cur * 0.96;
                d.realtimePower = p > 1000 ? (p / 1000).toFixed(2) + ' kW' : Math.round(p) + ' W';
                d.powerVal = p;
            }

            // COP 估算
            const outT = parseFloat(d.waterOutTemp);
            const backT = parseFloat(d.waterBackTemp);
            if (!isNaN(outT) && !isNaN(backT) && d.powerVal > 100) {
                const deltaT = outT - backT;
                d.copScore = deltaT > 0 ? (deltaT * 2000 / d.powerVal).toFixed(1) : '0.0';
            }

            return d;
        });
    }, []);

    const fetchData = useCallback(async (signal) => {
        try {
            const res = await api.get('/tuya/heat-pump/status', { signal });
            if (res.data.success && res.data.result) {
                parseStatus(res.data.result);
            }
        } catch (error) {
            if (error.code !== 'ERR_CANCELED') console.error('获取热泵数据失败:', error);
        } finally {
            if (!signal?.aborted) setLoading(false);
        }
    }, [parseStatus]);

    const fetchChartData = useCallback(async (signal) => {
        setChartLoading(true);
        try {
            const res = await api.get('/tuya/heat-pump/chart-data', { signal });
            if (res.data.success) {
                setChartData(res.data.result);
            }
        } catch (error) {
            if (error.code !== 'ERR_CANCELED') console.error('获取趋势数据失败:', error);
        } finally {
            if (!signal?.aborted) setChartLoading(false);
        }
    }, []);

    useEffect(() => {
        let stopped = false;
        let timer = 0;
        let controller = null;
        const poll = async () => {
            // 标签页在后台时不请求设备云接口；回到前台由 visibilitychange 立即补一次。
            if (document.hidden) {
                timer = -1;
                return;
            }
            controller = new AbortController();
            if (timer === 0) {
                await Promise.all([
                    fetchData(controller.signal),
                    fetchChartData(controller.signal),
                ]);
            } else {
                await fetchData(controller.signal);
            }
            if (!stopped && autoRefresh) timer = window.setTimeout(poll, 5000);
        };
        void poll();

        const handleVisibility = () => {
            if (stopped || document.hidden || !autoRefresh) return;
            window.clearTimeout(timer);
            void poll();
        };
        document.addEventListener('visibilitychange', handleVisibility);

        return () => {
            stopped = true;
            document.removeEventListener('visibilitychange', handleVisibility);
            window.clearTimeout(timer);
            controller?.abort();
        };
    }, [fetchData, fetchChartData, autoRefresh]);

    const handlePowerChange = async (checked) => {
        if (!data.online) return message.warning('设备离线');
        setSwitching(true);
        const prevState = data.powerOn;
        setData(prev => ({ ...prev, powerOn: checked }));

        try {
            const res = await api.post('/tuya/heat-pump/control', {
                commands: [{ code: DP_MAP.POWER, value: checked }]
            });
            if (res.data.success) {
                message.success(checked ? '设备已开启' : '设备已关闭');
                setTimeout(fetchData, 2000);
            } else {
                throw new Error(res.data.msg);
            }
        } catch (error) {
            message.error('控制失败: ' + error.message);
            setData(prev => ({ ...prev, powerOn: prevState }));
        } finally {
            setSwitching(false);
        }
    };

    // 拖动过程只更新本地显示；松手（onChangeComplete）才真正下发一次控制指令
    const handleTempDrag = (val) => {
        if (!data.online || !data.powerOn) return;
        if (tempBeforeDragRef.current === null) tempBeforeDragRef.current = data.targetTemp;
        setData(prev => ({ ...prev, targetTemp: val }));
    };

    const handleTempChange = async (val) => {
        if (!data.online || !data.powerOn) return;
        const prevState = tempBeforeDragRef.current ?? data.targetTemp;
        tempBeforeDragRef.current = null;
        setData(prev => ({ ...prev, targetTemp: val }));

        try {
            let dpCode = DP_MAP.TEMP_SET;
            if (data.mode === 'heating') dpCode = DP_MAP.SET_TANK;
            if (data.mode === 'cold') dpCode = DP_MAP.SET_COOL;

            const res = await api.post('/tuya/heat-pump/control', {
                commands: [{ code: dpCode, value: val }]
            });
            if (res.data.success) {
                message.success(`目标温度已设为 ${val}℃`);
            } else {
                throw new Error(res.data.msg);
            }
        } catch {
            message.error('调节温失败');
            setData(prev => ({ ...prev, targetTemp: prevState }));
        }
    };

    const formatTime = (ts) => ts ? new Date(ts).toLocaleTimeString() : '--:--:--';
    const waterTooHot = parseFloat(data.currentTemp) > 55;
    const currentTemp = parseFloat(data.currentTemp);
    const gaugePercent = Number.isFinite(currentTemp) ? Math.max(0, Math.min(100, ((currentTemp - 15) / 45) * 100)) : 0;

    return (
        <div className="page-view heat-pump-page fade-in">
            <header className="page-head heat-pump-heading">
                <div>
                    <h1>空气能</h1>
                    <p>温度、能耗与设备状态，一目了然</p>
                </div>
                <div className="page-head-actions">
                    <label className="settings-inline">
                        <Switch size="small" checked={autoRefresh} onChange={setAutoRefresh} aria-label="自动刷新" />
                        <span className="settings-note">自动刷新</span>
                    </label>
                    <button
                        type="button"
                        className="btn btn-sm"
                        onClick={() => { setLoading(true); fetchData(); fetchChartData(); }}
                    >
                        <ReloadOutlined spin={loading} />
                        刷新
                    </button>
                </div>
            </header>

            <div className={`heat-pump-connection${loading ? ' is-loading' : data.online ? ' is-online' : ''}`} role="status">
                <span>
                    {loading ? <ReloadOutlined spin /> : data.online ? <CheckCircleOutlined /> : <CloseCircleOutlined />}
                    {loading ? '正在获取设备状态…' : data.online ? '设备在线 · 实时监测中' : '设备离线 · 当前显示最近一次读数'}
                </span>
                <span>{loading ? '请稍候' : data.online ? `更新于 ${formatTime(data.lastUpdated)}` : '设备连接异常'}</span>
            </div>

            <div className="heat-pump-overview">
                <section className={`panel heat-pump-water${waterTooHot ? ' is-hot' : ''}`}>
                    <header className="panel-head">
                        <h2 className="panel-title"><FireOutlined />当前水温</h2>
                        <span className={`tag tone-${data.mode === 'heating' ? 'warn' : data.mode === 'cold' ? 'teal' : 'neutral'}`}>
                            {data.modeLabel}
                        </span>
                    </header>
                    <div className="panel-body">
                        <div className="heat-pump-gauge">
                            <svg viewBox="0 0 240 240" aria-hidden="true">
                                <path className="heat-pump-gauge-track" d="M 45 195 A 106 106 0 1 1 195 195" />
                                <path className="heat-pump-gauge-fill" d="M 45 195 A 106 106 0 1 1 195 195" pathLength="100" strokeDasharray={`${loading ? 0 : gaugePercent} 100`} />
                            </svg>
                            <div className="heat-pump-gauge-copy">
                                <span>当前水温</span>
                                <strong>{loading ? '—' : data.currentTemp}<sup>℃</sup></strong>
                                <span className={`tag tone-${waterTooHot ? 'danger' : data.powerOn ? 'info' : 'neutral'}`}>
                                    {waterTooHot ? '水温偏高' : data.powerOn ? '正在运行' : '设备待机'}
                                </span>
                            </div>
                            <div className="heat-pump-gauge-scale"><span>15℃</span><span>60℃</span></div>
                        </div>
                        <div className="heat-pump-environment">
                            <Readout icon={<GlobalOutlined />} label="室外温度" value={loading ? '—' : data.outdoorTemp} unit="℃" />
                            <Readout icon={<ThunderboltOutlined />} label="当前功率" value={loading ? '—' : data.realtimePower} foot={`能效估算 ${data.copScore}`} />
                        </div>
                    </div>
                </section>

                <section className="panel heat-pump-controls">
                    <header className="panel-head">
                        <h2 className="panel-title">
                            <ToolOutlined />
                            温控设置
                        </h2>
                        <span className="panel-meta">设备控制</span>
                    </header>
                    <div className="panel-body">
                        <div className="control-row">
                            <div>
                                <span className="control-label">主电源</span>
                                <p className="heat-pump-note">{data.powerOn ? '设备运行中' : '设备待机'}</p>
                            </div>
                            <Switch
                                checked={data.powerOn}
                                onChange={handlePowerChange}
                                loading={switching}
                                disabled={!data.online}
                                aria-label="主电源"
                            />
                        </div>

                        <div className="control-block">
                            <div className="control-row">
                                <span className="control-label">运行模式</span>
                                <span className="heat-pump-note">设备上报</span>
                            </div>
                            <div className="heat-pump-modes" aria-label={`当前运行模式：${data.modeLabel}`}>
                                {[['heating', '加热'], ['cold', '制冷'], ['auto', '自动']].map(([mode, label]) => (
                                    <span key={mode} className={data.mode === mode ? 'is-active' : ''}>{label}</span>
                                ))}
                            </div>
                        </div>

                        <div className="control-block">
                            <div className="control-row">
                                <span className="control-label">目标温度</span>
                                <strong className="control-value">{loading ? '—' : data.targetTemp}<span className="heat-pump-unit">℃</span></strong>
                            </div>
                            <Slider
                                min={15}
                                max={60}
                                value={typeof data.targetTemp === 'number' ? data.targetTemp : 45}
                                onChange={handleTempDrag}
                                onChangeComplete={handleTempChange}
                                disabled={!data.online || !data.powerOn}
                                aria-label="目标温度"
                            />
                            <div className="heat-pump-range-labels"><span>15℃</span><span>60℃</span></div>
                        </div>
                        <p className="heat-pump-control-note">
                            {!data.online ? '离线期间暂不可操作' : !data.powerOn ? '开启主电源后可调节目标温度' : '拖动滑块，松手后设置目标温度'}
                        </p>
                    </div>
                </section>
            </div>

            <div className="heat-pump-details">
                <section className="panel heat-pump-readings">
                    <header className="panel-head">
                        <h2 className="panel-title">
                            <DashboardOutlined />
                            实时读数
                        </h2>
                        <span className="panel-meta">6 项参数</span>
                    </header>
                    <div className="panel-body">
                        <div className="heat-pump-metrics">
                            {[
                                ['运行频率', data.runFreq, 'Hz'],
                                ['出水温度', data.waterOutTemp, '℃'],
                                ['回水温度', data.waterBackTemp, '℃'],
                                ['供电电压', data.acinVol, 'V'],
                                ['运行电流', data.runCurrent, 'A'],
                                ['模块温度', data.ipmTemp, '℃'],
                            ].map(([label, value, unit]) => (
                                <div className="heat-pump-metric" key={label}>
                                    <span>{label}</span>
                                    <strong>{loading ? '—' : value}<span className="heat-pump-unit">{unit}</span></strong>
                                </div>
                            ))}
                        </div>
                    </div>
                </section>
                <section className="panel heat-pump-trend">
                    <header className="panel-head">
                        <h2 className="panel-title">
                            <HistoryOutlined />
                            今日趋势
                        </h2>
                        <span className="chart-legend">
                            <span className="chart-legend-temp">温度</span>
                            <span className="chart-legend-power">功率</span>
                        </span>
                    </header>
                    <div className="panel-body">
                        <TrendChart data={chartData} loading={chartLoading} />
                    </div>
                </section>
            </div>
            <footer className="heat-pump-footer">
                <span>最后更新 {formatTime(data.lastUpdated)}</span>
                <span>{data.online ? '设备在线' : '设备离线'} · {autoRefresh ? '每 5 秒自动刷新' : '自动刷新已关闭'}</span>
            </footer>
        </div>
    );
};

export default AirEnergyMonitor;
