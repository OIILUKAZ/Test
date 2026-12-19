/*
 * Chess Sentinel — local Android compatibility module.
 * This is a native-app adaptation inspired by the public Chess Sentinel feature set.
 * It scores local move-quality, move-timing, consistency and position-complexity signals.
 * It does not contact external services and is not a definitive cheating verdict.
 */
(function () {
    "use strict";
    const clamp = (value, min, max) => Math.max(min, Math.min(max, value));
    let lastPublished = null;

    function evaluate(input) {
        if (!input || !input.enabled) return -1;
        const moves = (Array.isArray(input.opponentMoves) ? input.opponentMoves : [])
            .filter(move => Number.isFinite(Number(move.rawWinLoss)))
            .slice(-12);
        const times = (Array.isArray(input.thinkTimes) ? input.thinkTimes : [])
            .map(Number).filter(value => Number.isFinite(value) && value >= 0).slice(-12);
        // Avoid a misleading percentage until there is a useful sample.
        if (moves.length < 6) return -1;

        const losses = moves.map(move => clamp(Number(move.rawWinLoss), 0, 100));
        const meanLoss = losses.reduce((sum, value) => sum + value, 0) / losses.length;
        const variance = losses.reduce((sum, value) => sum + Math.pow(value - meanLoss, 2), 0) / losses.length;
        const lossDeviation = Math.sqrt(variance);
        const precision = clamp(1 - meanLoss / 25, 0, 1);
        const topMoveRate = losses.filter(value => value <= 2.0).length / losses.length;
        const consistency = clamp(1 - lossDeviation / 25, 0, 1);

        const timedMoves = moves.filter(move => Number(move.thinkMs) > 0);
        const fastPreciseRate = timedMoves.length >= 4
            ? timedMoves.filter(move => Number(move.thinkMs) <= 1600 && Number(move.rawWinLoss) <= 5).length / timedMoves.length
            : 0.20;

        let timingRegularity = 0.20;
        if (times.length >= 6) {
            const meanTime = times.reduce((sum, value) => sum + value, 0) / times.length;
            const timeVariance = times.reduce((sum, value) => sum + Math.pow(value - meanTime, 2), 0) / times.length;
            const coefficient = meanTime > 0 ? Math.sqrt(timeVariance) / meanTime : 1;
            timingRegularity = clamp(1 - coefficient / 1.15, 0, 1);
        }

        const complexMoves = moves.filter(move => Number(move.legalMovesCount) >= 18);
        const complexPrecision = complexMoves.length >= 3
            ? complexMoves.filter(move => Number(move.rawWinLoss) <= 5).length / complexMoves.length
            : 0.20;

        // Six transparent weighted indicators, not a calibrated probability.
        const risk = 22 * precision
            + 18 * topMoveRate
            + 12 * consistency
            + 14 * fastPreciseRate
            + 14 * timingRegularity
            + 20 * complexPrecision;
        return clamp(Math.round(risk), 1, 100);
    }

    function publish(value) {
        const score = Number.isInteger(value) ? value : -1;
        if (score === lastPublished) return;
        lastPublished = score;
        try {
            const bridge = window.AndroidChessBridge;
            if (bridge && typeof bridge.setSentinelRisk === "function") bridge.setSentinelRisk(score);
        } catch (_) {}
    }

    window.ChessSentinel = Object.freeze({
        update(input) { publish(evaluate(input)); },
        reset() { publish(-1); }
    });
})();
