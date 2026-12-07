package dev.first.myspringai.chap02_chatmodel_advanced.models;

/** S02_ChatModel_심화 S10 — 응답 구조를 record로 정의 (entity()의 매핑 대상) */
public record Movie(String title, int year, String director) {
}