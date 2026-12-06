package ar.edu.utn.frc.tup.p4.criteria.golden;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import java.util.ArrayList;
import java.util.List;

/**
 * Entregas de ejemplo por lenguaje y por combinación (backend + frontend), con los errores típicos de un
 * alumno. Son la base de los tests golden de cobertura: no se editan para acomodar un cambio de producción.
 */
public final class CoverageFixtures {

    /** Servicio Java con funciones largas, depuración, catch vacío y código muerto. */
    private static final String JAVA_SERVICE = """
            package ar.edu.demo;

            import java.util.ArrayList;
            import java.util.List;

            public class StudentService {

                private int unusedCounter;

                public List<String> processAll(List<String> a, int b, int c, int d, int e, int f) {
                    List<String> result = new ArrayList<>();
                    for (String x : a) {
                        if (x != null) {
                            if (x.length() > b) {
                                if (x.length() > c) {
                                    if (x.length() > d) {
                                        result.add(x.toUpperCase());
                                        System.out.println("added " + x);
                                    }
                                }
                            }
                        }
                    }
                    try {
                        result.add(String.valueOf(e / f));
                    } catch (Exception ex) {
                    }
                    return result;
                }

                private void neverCalled() {
                    int tmp = 1;
                }
            }
            """;

    /** Controlador Spring con rutas conocidas. */
    private static final String JAVA_CONTROLLER = """
            package ar.edu.demo;

            import java.util.List;
            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.PostMapping;
            import org.springframework.web.bind.annotation.RequestMapping;
            import org.springframework.web.bind.annotation.RestController;

            @RestController
            @RequestMapping("/students")
            public class StudentController {

                private final StudentService service = new StudentService();

                @GetMapping
                public List<String> list() {
                    return service.processAll(List.of("ana"), 1, 1, 1, 4, 2);
                }

                @PostMapping
                public String create(String name) {
                    return name;
                }
            }
            """;

    /** Programa C# con los mismos problemas. */
    private static final String CSHARP_PROGRAM = """
            using System;
            using System.Collections.Generic;

            namespace Demo
            {
                public class StudentService
                {
                    private int unusedCounter;

                    public List<string> ProcessAll(List<string> a, int b, int c, int d, int e, int f)
                    {
                        var result = new List<string>();
                        foreach (var x in a)
                        {
                            if (x != null)
                            {
                                if (x.Length > b)
                                {
                                    if (x.Length > c)
                                    {
                                        if (x.Length > d)
                                        {
                                            result.Add(x.ToUpper());
                                            Console.WriteLine("added " + x);
                                        }
                                    }
                                }
                            }
                        }
                        try
                        {
                            result.Add((e / f).ToString());
                        }
                        catch (Exception ex)
                        {
                        }
                        return result;
                    }

                    private void NeverCalled()
                    {
                        int tmp = 1;
                    }
                }
            }
            """;

    /** API mínima de ASP.NET. */
    private static final String ASPNET_PROGRAM = """
            using Microsoft.EntityFrameworkCore;

            var builder = WebApplication.CreateBuilder(args);
            builder.Services.AddDbContext<SchoolContext>();
            var app = builder.Build();

            app.MapGet("/students", (SchoolContext db) => db.Students.ToList());
            app.MapPost("/students", (SchoolContext db, Student student) => { db.Add(student); db.SaveChanges(); });
            app.Run();

            public class Student { public int Id { get; set; } public string Name { get; set; } }

            public class SchoolContext : DbContext
            {
                public DbSet<Student> Students { get; set; }
            }
            """;

    /** Script JavaScript con depuración y funciones largas. */
    private static final String JS_APP = """
            const fs = require('fs');
            const unusedHelper = require('./helper');

            function processAll(a, b, c, d, e, f) {
              const result = [];
              for (const x of a) {
                if (x) {
                  if (x.length > b) {
                    if (x.length > c) {
                      if (x.length > d) {
                        result.push(x.toUpperCase());
                        console.log('added ' + x);
                      }
                    }
                  }
                }
              }
              try {
                result.push(String(e / f));
              } catch (err) {
              }
              return result;
            }

            function neverCalled() {
              const tmp = 1;
            }

            module.exports = { processAll };
            """;

    /** Componente y servicio Angular con los mismos problemas. */
    private static final String TS_COMPONENT = """
            import { Component, OnInit } from '@angular/core';
            import { StudentService } from './student.service';

            @Component({ selector: 'app-students', templateUrl: './students.component.html' })
            export class StudentsComponent implements OnInit {
              students: string[] = [];
              private unusedCounter = 0;

              constructor(private service: StudentService) {}

              ngOnInit(): void {
                this.service.list().subscribe(list => {
                  console.log('loaded', list);
                  this.students = list;
                });
              }

              processAll(a: string[], b: number, c: number, d: number, e: number, f: number): string[] {
                const result: string[] = [];
                for (const x of a) {
                  if (x) {
                    if (x.length > b) {
                      if (x.length > c) {
                        if (x.length > d) {
                          result.push(x.toUpperCase());
                        }
                      }
                    }
                  }
                }
                try {
                  result.push(String(e / f));
                } catch (err) {
                }
                return result;
              }
            }
            """;

    /** Servicio HTTP de Angular. */
    private static final String TS_SERVICE = """
            import { Injectable } from '@angular/core';
            import { HttpClient } from '@angular/common/http';
            import { Observable } from 'rxjs';

            @Injectable({ providedIn: 'root' })
            export class StudentService {
              constructor(private http: HttpClient) {}

              list(): Observable<string[]> {
                return this.http.get<string[]>('/api/students');
              }
            }
            """;

    /** Plantilla del componente Angular. */
    private static final String TS_TEMPLATE = """
            <main>
              <section>
                <article *ngFor="let student of students">{{ student }}</article>
              </section>
            </main>
            """;

    /** Respuesta SQL con los vicios clásicos. */
    private static final String SQL_ANSWER = """
            SELECT *
            FROM students s, grades g
            WHERE s.id = g.student_id AND g.value > 6
            ORDER BY s.name;
            """;

    private CoverageFixtures() {
    }

    /**
     * Entrega Java.
     * @return los archivos
     */
    public static List<SourceFile> java() {
        return List.of(file("src/main/java/ar/edu/demo/StudentService.java", JAVA_SERVICE));
    }

    /**
     * Entrega C#.
     * @return los archivos
     */
    public static List<SourceFile> csharp() {
        return List.of(file("src/StudentService.cs", CSHARP_PROGRAM));
    }

    /**
     * Entrega JavaScript.
     * @return los archivos
     */
    public static List<SourceFile> javascript() {
        return List.of(file("src/app.js", JS_APP));
    }

    /**
     * Entrega TypeScript (Angular).
     * @return los archivos
     */
    public static List<SourceFile> typescript() {
        return List.of(file("src/app/students.component.ts", TS_COMPONENT),
                file("src/app/student.service.ts", TS_SERVICE),
                file("src/app/students.component.html", TS_TEMPLATE));
    }

    /**
     * Entrega SQL.
     * @return los archivos
     */
    public static List<SourceFile> sql() {
        return List.of(file("answer.sql", SQL_ANSWER));
    }

    /**
     * Java con Angular: backend en la raíz {@code api/} y frontend en {@code web/}.
     * @return los archivos
     */
    public static List<SourceFile> javaAngular() {
        return merge(prefixed("api/", java()), prefixed("web/", typescript()));
    }

    /**
     * Spring con un frontend JavaScript.
     * @return los archivos
     */
    public static List<SourceFile> springFront() {
        List<SourceFile> backend = new ArrayList<>(java());
        backend.add(file("src/main/java/ar/edu/demo/StudentController.java", JAVA_CONTROLLER));
        return merge(prefixed("api/", backend), prefixed("web/", javascript()));
    }

    /**
     * C# con un frontend JavaScript.
     * @return los archivos
     */
    public static List<SourceFile> csharpJs() {
        return merge(prefixed("api/", csharp()), prefixed("web/", javascript()));
    }

    /**
     * ASP.NET con EF y un frontend TypeScript.
     * @return los archivos
     */
    public static List<SourceFile> aspnetEfFront() {
        return merge(prefixed("api/", List.of(file("Program.cs", ASPNET_PROGRAM))), prefixed("web/", typescript()));
    }

    private static List<SourceFile> prefixed(String root, List<SourceFile> files) {
        return files.stream().map(item -> file(root + item.getPath(), item.getContent())).toList();
    }

    private static List<SourceFile> merge(List<SourceFile> first, List<SourceFile> second) {
        List<SourceFile> all = new ArrayList<>(first);
        all.addAll(second);
        return List.copyOf(all);
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
