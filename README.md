<div align="center">

# 🏦 Banking Transaction Management System

### A transaction-processing system focused on financial consistency, reliability, and concurrency.

A full-stack banking simulation application designed to manage customer accounts and financial transactions while exploring transaction integrity, concurrent processing, and performance evaluation.

<br/>

![Java](https://img.shields.io/badge/Java-21-orange?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-Backend-brightgreen?style=for-the-badge&logo=springboot&logoColor=white)
![React](https://img.shields.io/badge/React-Frontend-61DAFB?style=for-the-badge&logo=react&logoColor=black)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Database-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)

<br/>

[Overview](#overview) • [Features](#features) • [Architecture](#system-architecture) • [Tech Stack](#technology-stack) • [Testing](#testing--benchmarking) • [Setup](#getting-started)

</div>

---

## Overview

The **Banking Transaction Management System (BTMS)** is a full-stack application that simulates core banking operations, including deposits, withdrawals, and account-to-account transfers.

The system focuses on building a structured backend architecture, maintaining financial consistency, handling concurrent transactions, and evaluating transaction-processing performance through a configurable workload simulator.

The project serves as an exploration of backend engineering concepts such as database transactions, concurrency control, authentication, validation, and reliability.

---

## Features

### 👤 Customer & Account Management

- Customer registration and authentication
- Account creation and management
- Account balance inquiry
- Account status management

### 💳 Banking Operations

- Deposits
- Withdrawals
- Account-to-account transfers
- Transaction history
- Transaction details

### 🔒 Transaction Integrity

- Prevention of overdrafts
- Atomic transaction processing
- Transaction rollback on failure
- Concurrent transaction handling
- Idempotency-based duplicate transaction prevention
- Financial transaction records
- Audit tracking

### 🛡️ Access Control & Administration

- Role-based access control
- Customer and Admin roles
- Customer account ownership validation
- Account status control
- Transaction monitoring
- Audit record review

### ⚙️ Transaction Simulator

- Sequential transaction processing
- Concurrent transaction processing
- Configurable worker threads
- Workload generation for up to 50,000 transactions
- Transaction execution statistics
- Performance comparison between execution modes

---

## System Architecture

The application follows a **modular monolithic architecture**, with responsibilities separated across frontend, backend layers, and database components.

```mermaid
flowchart TD

    A[React Frontend] --> B[REST API]

    B --> C[Spring Boot Application]

    C --> D[Security & Validation]

    D --> E[Controller Layer]

    E --> F[Service Layer]

    F --> G[Transaction Management]

    G --> H[Repository Layer]

    H --> I[(PostgreSQL)]

    J[Transaction Simulator] --> F
```

### Architecture Components

| Component | Responsibility |
|---|---|
| Frontend | User interface for banking operations |
| REST API | Communication between frontend and backend |
| Security Layer | Authentication and access control |
| Controller Layer | API request handling |
| Service Layer | Banking logic and business rules |
| Transaction Management | Atomic transaction execution and consistency |
| Repository Layer | Database access |
| PostgreSQL | Persistent data storage |
| Transaction Simulator | Generates sequential and concurrent workloads |

---

## Technology Stack

### Frontend

| Technology | Purpose |
|---|---|
| React | UI development |
| JavaScript | Frontend programming |
| Vite | Development server and build tooling |
| CSS | Styling |
| React Router | Client-side navigation |
| Fetch API | Backend communication |

### Backend

| Technology | Purpose |
|---|---|
| Java 21 | Backend programming language |
| Spring Boot | Application framework |
| Spring Security | Authentication and authorization |
| Spring Data JPA | Data persistence |
| Hibernate | ORM |
| REST API | Backend communication |

### Database

| Technology | Purpose |
|---|---|
| PostgreSQL | Relational database |
| Flyway | Database schema migrations |

### Testing

| Technology | Purpose |
|---|---|
| JUnit 5 | Unit and application testing |
| Mockito | Mocking dependencies |
| Testcontainers | Database integration testing |

---

## Database Design

The database will support the core banking workflow through the following entities.

| Entity | Responsibility |
|---|---|
| Customer | Customer information |
| User | Authentication-related information |
| Role | Access roles |
| Account | Account details and current balances |
| Transaction | Records banking operations |
| Ledger Entry | Records debit and credit movements |
| Audit Record | Tracks system and administrative events |
| Benchmark Run | Stores simulation execution details |
| Benchmark Metrics | Stores performance measurements |

---

## Transaction Processing

The system is designed to handle financial operations while maintaining consistency and integrity.

### Transaction Principles

- **Atomicity:** Operations are executed as a single database transaction where required.
- **Consistency:** Business rules and database constraints protect financial data.
- **Concurrency Control:** Concurrent operations are managed to prevent conflicting balance updates.
- **Idempotency:** Duplicate requests can be handled without unintentionally executing the same financial operation multiple times.
- **Rollback:** Failed operations can be reverted through database transaction management.

---

## Testing & Benchmarking

The project will incorporate testing at different levels to validate correctness and reliability.

### Testing

- Unit testing
- API testing
- Integration testing
- Database integration testing
- Transaction rollback testing
- Concurrent transaction testing
- Idempotency testing
- Financial consistency validation

### Performance Benchmarking

The transaction simulator will evaluate transaction processing under different execution conditions.

Metrics include:

- Total execution time
- Transactions per second (TPS)
- Average transaction latency
- 95th percentile latency (p95)
- 99th percentile latency (p99)
- Successful transactions
- Failed transactions
- Rejected transactions

The benchmark will compare sequential and concurrent transaction processing using configurable workloads.

---

## Project Structure

```text
banking-transaction-management-system/
│
├── frontend/
│   └── React application
│
├── backend/
│   └── Spring Boot application
│
├── docs/
│   └── Project documentation
│
└── README.md
```

---

## Getting Started

> Setup and installation instructions will be added as the project components are implemented.

---

## Project Scope

This project is a simulated banking application developed for learning, engineering experimentation, and transaction-processing analysis.

It is not intended to serve as real banking infrastructure or process real financial transactions.

---

<div align="center">

**Banking Transaction Management System**

Built to explore reliable transaction processing and backend engineering.

</div>
