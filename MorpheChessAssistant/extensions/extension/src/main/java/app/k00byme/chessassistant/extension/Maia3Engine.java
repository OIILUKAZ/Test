package app.k00byme.chessassistant.extension;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * On-device Maia-3 inference. Maia predicts human moves; it is not a
 * minimax search engine and never substitutes an external best-move service.
 *
 * ONNX exports are fetched on demand and cached in the app-private files dir.
 * Exactly one model session is resident at a time.
 */
final class Maia3Engine {
    private static final String TAG = "ChessAssistant.Maia3";
    private static final String MODEL_DIR = "maia3";
    private static final String MODEL_BASE =
            "https://huggingface.co/bqrio/maia3-onnx/resolve/main/";
    private static final Object SESSION_LOCK = new Object();
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ChessAssistant-Maia3-loader");
        t.setDaemon(true);
        return t;
    });

    static final class ModelSpec {
        final String id;
        final String label;
        final String file;
        final long expectedBytes;

        ModelSpec(String id, String label, String file, long expectedBytes) {
            this.id = id;
            this.label = label;
            this.file = file;
            this.expectedBytes = expectedBytes;
        }
    }

    static final ModelSpec[] MODELS = {
        new ModelSpec("maia3_5m", "Maia-3 5M · 21 MB",
                "maia3-5m.fp32.onnx", 21_000_000L),
        new ModelSpec("maia3_23m", "Maia-3 23M · 91 MB",
                "maia3-23m.fp32.onnx", 91_000_000L),
        new ModelSpec("maia3_79m", "Maia-3 79M · 312 MB",
                "maia3-79m.fp32.onnx", 311_700_000L)
    };

    static final class Prediction {
        final String move;
        final double policyProbability;
        final double evaluationWhite;

        Prediction(String move, double policyProbability, double evaluationWhite) {
            this.move = move;
            this.policyProbability = policyProbability;
            this.evaluationWhite = evaluationWhite;
        }
    }

    static final class Analysis {
        final String bestMove;
        final double evaluationWhite;
        final double confidence;
        final List<Prediction> predictions;

        Analysis(String bestMove, double evaluationWhite, double confidence,
                 List<Prediction> predictions) {
            this.bestMove = bestMove == null ? "" : bestMove;
            this.evaluationWhite = evaluationWhite;
            this.confidence = confidence;
            this.predictions = predictions == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(predictions));
        }
    }

    private static volatile OrtEnvironment environment;
    private static volatile OrtSession session;
    private static volatile String activeModelId = "";
    private static volatile String selectedModelId = "maia3_5m";
    private static volatile String loadingModelId = "";
    private static volatile boolean loading;
    private static volatile String lastError = "";
    private static volatile Context appContext;

    private Maia3Engine() {}

    static ModelSpec model(String id) {
        for (ModelSpec spec : MODELS) if (spec.id.equals(id)) return spec;
        return MODELS[0];
    }

    static String normalizeModelId(String id) {
        return model(id).id;
    }

    static String getModelLabel(String id) {
        return model(id).label;
    }

    static String getActiveModelLabel() {
        return getModelLabel(activeModelId);
    }

    static String getLastError() {
        return lastError;
    }

    static boolean isReady(String modelId) {
        return session != null && model(modelId).id.equals(activeModelId);
    }

    static boolean isLoading() {
        return loading;
    }

    static void initializeAsync(Context context, String modelId) {
        if (context == null) return;
        appContext = context.getApplicationContext();
        selectedModelId = normalizeModelId(modelId);
        final String wanted = selectedModelId;
        synchronized (SESSION_LOCK) {
            if (session != null && wanted.equals(activeModelId)) return;
            if (loading && wanted.equals(loadingModelId)) return;
            if (loading) return;
            loading = true;
            loadingModelId = wanted;
        }
        LOADER.execute(() -> {
            try {
                synchronized (SESSION_LOCK) {
                    closeSessionLocked();
                    ModelSpec spec = model(wanted);
                    File modelFile = ensureModelFile(appContext, spec);
                    OrtEnvironment env = environment;
                    if (env == null) {
                        env = OrtEnvironment.getEnvironment();
                        environment = env;
                    }
                    OrtSession.SessionOptions options = new OrtSession.SessionOptions();
                    try {
                        options.setIntraOpNumThreads(Math.max(1,
                                Math.min(2, Runtime.getRuntime().availableProcessors() - 1)));
                        options.setInterOpNumThreads(1);
                        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT);
                        session = env.createSession(modelFile.getAbsolutePath(), options);
                    } finally {
                        options.close();
                    }
                    activeModelId = wanted;
                    lastError = "";
                    Log.i(TAG, "Loaded " + spec.label + " from " + modelFile.getAbsolutePath());
                }
            } catch (Throwable error) {
                lastError = safeMessage(error);
                Log.e(TAG, "Could not load " + wanted + ": " + lastError, error);
                synchronized (SESSION_LOCK) {
                    closeSessionLocked();
                    activeModelId = "";
                }
            } finally {
                loading = false;
                loadingModelId = "";
                String next = selectedModelId;
                if (!next.equals(wanted) && appContext != null) {
                    initializeAsync(appContext, next);
                }
            }
        });
    }

    private static void closeSessionLocked() {
        OrtSession current = session;
        session = null;
        if (current != null) {
            try { current.close(); } catch (Throwable ignored) {}
        }
        activeModelId = "";
    }

    private static File ensureModelFile(Context context, ModelSpec spec) throws Exception {
        File dir = new File(context.getFilesDir(), MODEL_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new java.io.IOException("não foi possível criar a pasta privada Maia-3");
        }
        File target = new File(dir, spec.file);
        // The model card lists sizes rounded to MB; accept a small metadata variance.
        if (target.isFile() && target.length() >= spec.expectedBytes * 0.90d) return target;

        File temporary = new File(dir, spec.file + ".download");
        if (temporary.exists()) temporary.delete();
        HttpURLConnection connection = null;
        long written = 0L;
        try {
            URL url = new URL(MODEL_BASE + spec.file);
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(25000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("User-Agent", "ChessAssistant-Maia3/1.0");
            connection.setRequestProperty("Accept", "application/octet-stream");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("download Maia-3 HTTP " + code);
            }
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream raw = new FileOutputStream(temporary);
                 BufferedOutputStream output = new BufferedOutputStream(raw)) {
                byte[] buffer = new byte[128 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                    written += count;
                }
                output.flush();
                raw.getFD().sync();
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
        if (written < spec.expectedBytes * 0.90d) {
            temporary.delete();
            throw new java.io.IOException("arquivo Maia-3 incompleto (" + written + " bytes)");
        }
        if (target.exists() && !target.delete()) {
            temporary.delete();
            throw new java.io.IOException("não foi possível substituir o modelo Maia-3");
        }
        if (!temporary.renameTo(target)) {
            temporary.delete();
            throw new java.io.IOException("não foi possível finalizar o download Maia-3");
        }
        return target;
    }

    static Analysis analyze(Context context, String fen, String modelId,
                            int selfElo, int opponentElo) throws Exception {
        if (context == null) throw new IllegalArgumentException("Contexto ausente");
        String wanted = normalizeModelId(modelId);
        initializeAsync(context, wanted);
        long deadline = SystemClock.elapsedRealtime() + 300000L;
        while (!isReady(wanted) && SystemClock.elapsedRealtime() < deadline) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("análise Maia-3 cancelada");
            }
            if (!loading && !lastError.isEmpty()) {
                throw new java.io.IOException(lastError);
            }
            Thread.sleep(100L);
        }
        if (!isReady(wanted)) {
            throw new java.io.IOException(lastError.isEmpty()
                    ? "tempo limite ao carregar Maia-3" : lastError);
        }

        synchronized (SESSION_LOCK) {
            if (session == null || !wanted.equals(activeModelId)) {
                throw new java.io.IOException("o modelo selecionado foi alterado durante a análise");
            }
            return inferLocked(fen, selfElo, opponentElo);
        }
    }

    private static Analysis inferLocked(String fen, int selfElo, int opponentElo) throws Exception {
        Board board = new Board();
        board.loadFromFen(fen);
        boolean blackToMove = fen.trim().split("\\s+")[1].equals("b");
        List<Move> legalMoves = board.legalMoves();
        if (legalMoves == null || legalMoves.isEmpty()) {
            throw new java.io.IOException("não há jogadas legais nesta posição");
        }

        float[] tokens = tokenizeFen(fen, blackToMove);
        Map<String, OnnxTensor> inputs = new HashMap<>();
        try (OnnxTensor boardTensor = tensor(tokens, new long[]{1, 64, 12});
             OnnxTensor selfTensor = tensor(new float[]{selfElo}, new long[]{1});
             OnnxTensor opponentTensor = tensor(new float[]{opponentElo}, new long[]{1});
             OrtSession.Result result = runSession(inputs, boardTensor, selfTensor, opponentTensor)) {
            float[] moveLogits = flatten(result.get("logits_move").get().getValue());
            float[] valueLogits = flatten(result.get("logits_value").get().getValue());
            if (moveLogits.length < 4352 || valueLogits.length < 3) {
                throw new java.io.IOException("saída ONNX Maia-3 incompatível");
            }

            final ArrayList<IndexedMove> scored = new ArrayList<>();
            float max = Float.NEGATIVE_INFINITY;
            for (Move legal : legalMoves) {
                String uci = legal.toString().toLowerCase(Locale.US);
                String modelUci = blackToMove ? mirrorMove(uci) : uci;
                int index = moveIndex(modelUci);
                if (index < 0 || index >= moveLogits.length) continue;
                float logit = moveLogits[index];
                if (Float.isNaN(logit) || Float.isInfinite(logit)) continue;
                scored.add(new IndexedMove(uci, logit));
                if (logit > max) max = logit;
            }
            if (scored.isEmpty()) throw new java.io.IOException("Maia-3 não encontrou jogadas válidas");

            double total = 0.0;
            for (IndexedMove move : scored) {
                move.probability = Math.exp(Math.max(-80.0,
                        (double) move.logit - (double) max));
                total += move.probability;
            }
            if (!(total > 0.0)) throw new java.io.IOException("probabilidades Maia-3 inválidas");
            for (IndexedMove move : scored) move.probability /= total;
            scored.sort(Comparator.comparingDouble((IndexedMove m) -> m.probability).reversed());

            double[] wdl = softmax3(valueLogits);
            // Maia's value head is from the side-to-move perspective.
            double valueForMover = wdl[2] - wdl[0];
            double valueWhite = blackToMove ? -valueForMover : valueForMover;
            IndexedMove top = scored.get(0);
            Prediction prediction = new Prediction(top.uci, top.probability, valueWhite);
            return new Analysis(top.uci, valueWhite, top.probability,
                    Collections.singletonList(prediction));
        } finally {
            inputs.clear();
        }
    }

    private static OrtSession.Result runSession(Map<String, OnnxTensor> inputs,
                                                OnnxTensor board, OnnxTensor self,
                                                OnnxTensor opponent) throws Exception {
        inputs.put("tokens", board);
        inputs.put("elo_self", self);
        inputs.put("elo_oppo", opponent);
        return session.run(inputs);
    }

    private static OnnxTensor tensor(float[] values, long[] shape) throws Exception {
        ByteBuffer bytes = ByteBuffer.allocateDirect(values.length * 4)
                .order(ByteOrder.nativeOrder());
        FloatBuffer buffer = bytes.asFloatBuffer();
        buffer.put(values);
        buffer.rewind();
        return OnnxTensor.createTensor(environment, buffer, shape);
    }

    private static float[] tokenizeFen(String fen, boolean blackToMove) throws Exception {
        String[] fields = fen.trim().split("\\s+");
        String[] ranks = fields[0].split("/");
        if (ranks.length != 8) throw new IllegalArgumentException("FEN inválida");
        char[][] board = new char[8][8];
        for (int row = 0; row < 8; row++) {
            int file = 0;
            for (int i = 0; i < ranks[row].length(); i++) {
                char ch = ranks[row].charAt(i);
                if (ch >= '1' && ch <= '8') {
                    int spaces = ch - '0';
                    while (spaces-- > 0 && file < 8) board[row][file++] = '.';
                } else if ("pnbrqkPNBRQK".indexOf(ch) >= 0 && file < 8) {
                    board[row][file++] = ch;
                } else {
                    throw new IllegalArgumentException("FEN inválida");
                }
            }
            if (file != 8) throw new IllegalArgumentException("FEN inválida");
        }

        float[] tokens = new float[64 * 12];
        for (int row = 0; row < 8; row++) {
            for (int file = 0; file < 8; file++) {
                char piece = board[row][file];
                if (piece == '.') continue;
                int actualRank = 7 - row;
                int modelRank = blackToMove ? 7 - actualRank : actualRank;
                if (blackToMove) {
                    piece = Character.isUpperCase(piece)
                            ? Character.toLowerCase(piece) : Character.toUpperCase(piece);
                }
                int kind;
                switch (Character.toLowerCase(piece)) {
                    case 'p': kind = 0; break;
                    case 'n': kind = 1; break;
                    case 'b': kind = 2; break;
                    case 'r': kind = 3; break;
                    case 'q': kind = 4; break;
                    case 'k': kind = 5; break;
                    default: throw new IllegalArgumentException("peça FEN inválida");
                }
                int colorOffset = Character.isUpperCase(piece) ? 0 : 6;
                int square = modelRank * 8 + file;
                tokens[square * 12 + colorOffset + kind] = 1.0f;
            }
        }
        return tokens;
    }

    private static String mirrorMove(String uci) {
        if (uci == null || uci.length() < 4) return "";
        String from = uci.substring(0, 2);
        String to = uci.substring(2, 4);
        return mirrorSquare(from) + mirrorSquare(to) + uci.substring(4);
    }

    private static String mirrorSquare(String square) {
        int rank = Character.digit(square.charAt(1), 10);
        return square.charAt(0) + String.valueOf(9 - rank);
    }

    private static int moveIndex(String uci) {
        if (uci == null || uci.length() < 4) return -1;
        int ff = uci.charAt(0) - 'a';
        int fr = Character.digit(uci.charAt(1), 10) - 1;
        int tf = uci.charAt(2) - 'a';
        int tr = Character.digit(uci.charAt(3), 10) - 1;
        if (ff < 0 || ff > 7 || tf < 0 || tf > 7 || fr < 0 || fr > 7 || tr < 0 || tr > 7) return -1;
        if (uci.length() > 4) {
            int promotion;
            switch (Character.toLowerCase(uci.charAt(4))) {
                case 'q': promotion = 0; break;
                case 'r': promotion = 1; break;
                case 'b': promotion = 2; break;
                case 'n': promotion = 3; break;
                default: return -1;
            }
            return 4096 + (ff * 8 + tf) * 4 + promotion;
        }
        int from = fr * 8 + ff;
        int to = tr * 8 + tf;
        return from * 64 + to;
    }

    private static double[] softmax3(float[] logits) {
        float max = Math.max(logits[0], Math.max(logits[1], logits[2]));
        double a = Math.exp(logits[0] - max);
        double b = Math.exp(logits[1] - max);
        double c = Math.exp(logits[2] - max);
        double sum = a + b + c;
        if (!(sum > 0.0)) return new double[]{0.0, 1.0, 0.0};
        return new double[]{a / sum, b / sum, c / sum};
    }

    private static float[] flatten(Object value) throws Exception {
        ArrayList<Float> values = new ArrayList<>();
        flattenRecursive(value, values);
        float[] output = new float[values.size()];
        for (int i = 0; i < values.size(); i++) output[i] = values.get(i);
        return output;
    }

    private static void flattenRecursive(Object value, List<Float> output) throws Exception {
        if (value == null) return;
        if (value instanceof Number) {
            output.add(((Number) value).floatValue());
            return;
        }
        if (!value.getClass().isArray()) {
            throw new IllegalArgumentException("tipo de saída ONNX desconhecido");
        }
        int n = Array.getLength(value);
        for (int i = 0; i < n; i++) flattenRecursive(Array.get(value, i), output);
    }

    private static String safeMessage(Throwable error) {
        String message = error == null ? "" : error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = error == null ? "falha desconhecida" : error.getClass().getSimpleName();
        }
        return message.length() > 140 ? message.substring(0, 140) : message;
    }

    private static final class IndexedMove {
        final String uci;
        final float logit;
        double probability;

        IndexedMove(String uci, float logit) {
            this.uci = uci;
            this.logit = logit;
        }
    }
}
