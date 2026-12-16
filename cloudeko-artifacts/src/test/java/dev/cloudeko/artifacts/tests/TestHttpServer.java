package dev.cloudeko.artifacts.tests;

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;

final class TestHttpServer {

  record Request(String path, MultiMap headers) {
  }

  private final Vertx vertx;
  private final Map<String, Buffer> contentByPath = new HashMap<>();
  private final Map<String, Queue<Handler<HttpServerRequest>>> answersByPath = new HashMap<>();
  private final List<Promise<Request>> requests = new ArrayList<>();
  private int received;
  private int taken;
  private HttpServer server;

  TestHttpServer(Vertx vertx) {
    this.vertx = vertx;
  }

  Future<Void> listen() {
    return vertx.createHttpServer().requestHandler(this::handle).listen(0, "127.0.0.1")
        .onSuccess(listening -> server = listening).mapEmpty();
  }

  String url(String path) {
    return "http://127.0.0.1:" + server.actualPort() + path;
  }

  synchronized void serve(String path, String content) {
    contentByPath.put(path, Buffer.buffer(content));
  }

  synchronized void answerNext(String path, Handler<HttpServerRequest> answer) {
    answersByPath.computeIfAbsent(path, _ -> new ArrayDeque<>()).add(answer);
  }

  synchronized Future<Request> nextRequest() {
    return getRequest(taken++).future();
  }

  synchronized int countRequests() {
    return received;
  }

  synchronized void respond(HttpServerRequest request) {
    Buffer content = contentByPath.get(request.path());
    String range = request.getHeader("Range");
    if (content == null) {
      request.response().setStatusCode(404).end();
    } else if (range == null) {
      request.response().end(content);
    } else {
      int from = Integer.parseInt(range.substring("bytes=".length(), range.length() - 1));
      request.response().setStatusCode(206).putHeader("Content-Range", "bytes " + from + "-" + (content.length() - 1)
          + "/" + content.length()).end(content.getBuffer(from, content.length()));
    }
  }

  synchronized Future<Void> sendPart(HttpServerRequest request, int bytes) {
    Buffer content = contentByPath.get(request.path());
    return request.response().putHeader("Content-Length", String.valueOf(content.length())).write(content.getBuffer(
        0, bytes));
  }

  private synchronized void handle(HttpServerRequest request) {
    getRequest(received++).complete(new Request(request.path(), MultiMap.caseInsensitiveMultiMap().addAll(request
        .headers())));
    Handler<HttpServerRequest> answer = answersByPath.getOrDefault(request.path(), new ArrayDeque<>()).poll();
    if (answer == null) {
      respond(request);
    } else {
      answer.handle(request);
    }
  }

  private Promise<Request> getRequest(int index) {
    while (requests.size() <= index) {
      requests.add(Promise.promise());
    }
    return requests.get(index);
  }
}
