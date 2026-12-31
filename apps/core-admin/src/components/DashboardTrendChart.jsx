import { useId } from 'react';

const series = [
    { key: 'users', name: '新用户', color: 'var(--blue)' },
    { key: 'orders', name: '新订单', color: 'var(--leaf-text)' },
];

// 每段的控制点与两端同高，让曲线保持在相邻两天的实际数值之间。
function trendLine(points, key, step, max) {
    return points.map((point, index) => {
        const x = index * step;
        const y = 100 - point[key] * 100 / max;
        if (!index) return 'M0 ' + y;
        const mid = x - step / 2;
        const previousY = 100 - points[index - 1][key] * 100 / max;
        return 'C' + [mid, previousY, mid, y, x, y].join(' ');
    }).join(' ');
}

export default function DashboardTrendChart({ data }) {
    const id = useId();
    if (!data.length) return <div className="chart-placeholder">暂无趋势数据</div>;
    const peak = Math.max(...data.map(({ users, orders }) => Math.max(users, orders)));
    const max = Math.max(4, Math.ceil(peak / 4) * 4);
    const step = 100 / Math.max(1, data.length - 1);
    return (
        <div className="dashboard-trend">
            <div className="chart-legend">
                {series.map(({ key, name, color }) => <span key={key} style={{ color }}>{name}</span>)}
            </div>
            <div className="trend-plot">
                {[0, 1, 2, 3, 4].map(tick => (
                    <div key={tick} className="trend-grid" style={{ bottom: tick * 25 + '%' }}>
                        <span>{tick * max / 4}</span>
                    </div>
                ))}
                <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                    {series.map(({ key, color }) => {
                        const path = trendLine(data, key, step, max);
                        const gradient = id + key;
                        return (
                            <g key={key}>
                                <linearGradient id={gradient} x1="0" y1="0" x2="0" y2="1">
                                    <stop offset="5%" stopColor={color} stopOpacity="0.18" />
                                    <stop offset="95%" stopColor={color} stopOpacity="0" />
                                </linearGradient>
                                <path d={path + ' L100 100 L0 100 Z'} fill={'url(#' + gradient + ')'} />
                                <path d={path} fill="none" stroke={color} strokeWidth="2" vectorEffect="non-scaling-stroke" />
                            </g>
                        );
                    })}
                </svg>
                {data.map((day, index) => (
                    <div key={day.date} className="trend-day" tabIndex={0} role="group"
                        aria-label={day.date + '，新用户 ' + day.users + '，新订单 ' + day.orders}
                        style={{ left: index * step + '%', width: step + '%' }}>
                        <span>{day.date}</span>
                        <div className="chart-tip" aria-hidden="true" style={index * step > 50 ? { right: '50%' } : { left: '50%' }}>
                            <strong>{day.date}</strong>
                            {series.map(({ key, name, color }) => <span key={key} style={{ color }}>{name}：{day[key]}</span>)}
                        </div>
                    </div>
                ))}
            </div>
        </div>
    );
}
